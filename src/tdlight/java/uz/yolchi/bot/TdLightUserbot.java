package uz.yolchi.bot;

import it.tdlight.*;
import it.tdlight.client.*;
import it.tdlight.jni.TdApi;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "yolchi.telegram.enabled", havingValue = "true")
public class TdLightUserbot implements UserbotGateway {
  private final Db db;
  private final Pipeline pipeline;
  private final Alerts alerts;
  private final Ingress ingress;
  private final SourceAccess sourceAccess;
  private final ExecutorService worker =
      new ThreadPoolExecutor(
          1,
          1,
          0,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<>(4096),
          Thread.ofPlatform().name("telegram-ingest").factory(),
          new ThreadPoolExecutor.AbortPolicy());
  private final Map<Long, String> usernames = new ConcurrentHashMap<>();
  private final java.util.concurrent.atomic.AtomicLong gapGeneration =
      new java.util.concurrent.atomic.AtomicLong();
  private volatile SimpleTelegramClient client;
  private SimpleTelegramClientFactory factory;
  private volatile String state = "STARTING";
  private volatile boolean recoveryNeeded = true;
  private volatile boolean recovering;
  private volatile boolean stopped;
  private long me;

  public TdLightUserbot(Db db, Pipeline pipeline, Alerts alerts, Ingress ingress, SourceAccess sourceAccess) {
    this.db = db;
    this.pipeline = pipeline;
    this.alerts = alerts;
    this.ingress = ingress;
    this.sourceAccess = sourceAccess;
  }

  @PostConstruct
  public void init() {
    Thread.ofPlatform().name("tdlight-start").start(this::start);
  }

  private synchronized void start() {
    try {
      Init.init();
      Log.setLogMessageHandler(0, new Slf4JLogMessageHandler());
      Path session = Path.of(System.getenv().getOrDefault("YOLCHI_SESSION_DIR", ".local/userbot"));
      Files.createDirectories(session);
      Files.setPosixFilePermissions(session, PosixFilePermissions.fromString("rwx------"));
      var settings =
          TDLibSettings.create(
              new APIToken(
                  Integer.parseInt(required("TELEGRAM_API_ID")), required("TELEGRAM_API_HASH")));
      settings.setDatabaseDirectoryPath(session.resolve("data"));
      settings.setDownloadedFilesDirectoryPath(session.resolve("downloads"));
      settings.setMessageDatabaseEnabled(false);
      settings.setChatInfoDatabaseEnabled(false);
      settings.setFileDatabaseEnabled(false);
      if (factory == null) factory = new SimpleTelegramClientFactory();
      var builder = factory.builder(settings);
      builder.addUpdateHandler(
          TdApi.UpdateAuthorizationState.class,
          u -> System.err.println("USERBOT_AUTH_STATE " + u.authorizationState.getClass().getSimpleName()));
      builder.addUpdateHandler(
          TdApi.UpdateNewMessage.class,
          u -> submit(() -> receive(u.message, u.message.editDate > 0)));
      builder.addUpdateHandler(
          TdApi.UpdateMessageContent.class, u -> submit(() -> edit(u.chatId, u.messageId)));
      builder.addUpdateHandler(
          TdApi.UpdateMessageEdited.class, u -> submit(() -> edit(u.chatId, u.messageId)));
      builder.addUpdateHandler(
          TdApi.UpdateDeleteMessages.class,
          u -> {
            if (u.isPermanent)
              submit(
                  () -> {
                    for (long id : u.messageIds) pipeline.deleted(1, u.chatId, id);
                  });
          });
      builder.addUpdateHandler(
          TdApi.UpdateUser.class,
          u -> {
            if (u.user.usernames != null && u.user.usernames.activeUsernames.length > 0)
              usernames.put(u.user.id, u.user.usernames.activeUsernames[0]);
            else usernames.remove(u.user.id);
          });
      builder.addUpdateHandler(
          TdApi.UpdateConnectionState.class,
          u -> {
            state = u.state.getClass().getSimpleName();
            if (!(u.state instanceof TdApi.ConnectionStateReady)) markRecovery();
          });
      // First login is performed only in an interactive operator terminal. Never expose OTP in HTTP
      // or logs.
      client = builder.build(AuthenticationSupplier.consoleLogin());
      me = client.getMeAsync().get(5, TimeUnit.MINUTES).id;
      db.update("update accounts set state='CONNECTED',last_seen=now(),detail='' where id=1");
      alerts.resolve("userbot");
      markRecovery();
    } catch (Exception e) {
      System.err.println("USERBOT_START_FAILURE type=" + e.getClass().getName()
          + " location=" + (e.getStackTrace().length == 0 ? "unknown" : e.getStackTrace()[0]));
      state = "AUTH_OR_CONNECTION_ERROR";
      db.update(
          "update accounts set state=?,detail='Lokal terminal va sessiya sozlamalarini tekshiring'"
              + " where id=1",
          state);
      alerts.raise("userbot", "Userbot ulanmadi. Sessiya va lokal sozlamalarni tekshiring.");
    }
  }

  private boolean submit(Runnable action) {
    try {
      worker.execute(
          () -> {
            try {
              action.run();
            } catch (Exception e) {
              markRecovery();
              alerts.raise(
                  "ingest_recovery",
                  "Qabul qilish uzildi. Faol monitoring davri bo‘yicha tiklash zarur.");
            }
          });
      return true;
    } catch (RejectedExecutionException e) {
      markRecovery();
      alerts.raise("ingest_capacity", "Qabul qilish navbati to‘ldi. Tiklash talab etiladi.");
      return false;
    }
  }

  private void receive(TdApi.Message m, boolean edit) {
    if (db.count(
            "select count(*) from sources s join monitoring p on p.chat_id=s.chat_id where"
                + " s.chat_id=? and s.account_id=1 and s.enabled and p.started_at<=? and"
                + " (p.stopped_at is null or p.stopped_at>?)",
            m.chatId,
            Timestamp.from(Instant.ofEpochSecond(m.date)),
            Timestamp.from(Instant.ofEpochSecond(m.date)))
        == 0) return;
    if (!(m.content instanceof TdApi.MessageText text)) { ingress.excludedMedia(1,m.chatId,m.id,Instant.ofEpochSecond(m.date)); return; }
    Long sender =
        m.forwardInfo == null
            ? (m.senderId instanceof TdApi.MessageSenderUser user ? user.userId : null)
            : (m.forwardInfo.origin instanceof TdApi.MessageOriginUser user
                ? user.senderUserId
                : null);
    Long reply =
        m.replyTo instanceof TdApi.MessageReplyToMessage r
                && (r.chatId == 0 || r.chatId == m.chatId)
            ? r.messageId
            : null;
    String link = null;
    try {
      var query = new TdApi.GetMessageLink();
      query.chatId = m.chatId;
      query.messageId = m.id;
      link = client.send(query).get(5, TimeUnit.SECONDS).link;
    } catch (Exception ignored) {
    }
    ingress.accept(
        new Pipeline.Incoming(
            1,
            m.chatId,
            m.id,
            sender,
            sender == null ? null : usernames.get(sender),
            Instant.ofEpochSecond(m.date),
            text.text.text,
            link,
            reply,
            edit,
            m.editDate));
  }

  private boolean edit(long chat, long message) {
    // Only fetch a specific already-observed message; never fetch reply history.
    if (db.count(
            "select count(*) from messages where account_id=1 and chat_id=? and message_id=?",
            chat,
            message)
        == 0) return true;
    try {
      receive(client.send(new TdApi.GetMessage(chat, message)).get(20, TimeUnit.SECONDS), true);
      return true;
    } catch (Exception e) {
      markRecovery();
      return false;
    }
  }

  public List<Map<String, Object>> groups() {
    var telegram = client;
    if (telegram == null || me == 0) throw new ApiError(503, "Userbot hali ulanmagan");
    try {
      // Only chat metadata is loaded; message history and group contents are never fetched.
      var ids = new LinkedHashSet<Long>();
      for (TdApi.ChatList list : List.of(new TdApi.ChatListMain(), new TdApi.ChatListArchive())) {
        boolean complete = false;
        while (!complete) {
          try { telegram.send(new TdApi.LoadChats(list, 100)).get(20, TimeUnit.SECONDS); }
          catch (ExecutionException error) {
            if (error.getCause() instanceof TelegramError failure && failure.getErrorCode() == 404)
              complete = true;
            else throw error;
          }
        }
        int limit = 100;
        while (true) {
          var chats = telegram.send(new TdApi.GetChats(list, limit)).get(20, TimeUnit.SECONDS);
          for (long id : chats.chatIds) ids.add(id);
          if (chats.chatIds.length < limit) break;
          limit = Math.multiplyExact(limit, 2);
        }
      }
      var matches = ids.stream().map(id -> telegram.send(new TdApi.GetChat(id))
          .thenCompose(chat -> currentGroup(telegram, chat))).toList();
      CompletableFuture.allOf(matches.toArray(CompletableFuture[]::new)).get(20, TimeUnit.SECONDS);
      return matches.stream().map(CompletableFuture::join).filter(Objects::nonNull)
          .sorted(Comparator.comparing(group -> group.get("title").toString(), String.CASE_INSENSITIVE_ORDER))
          .toList();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ApiError(503, "Guruhlar ro‘yxatini olish to‘xtatildi. Qayta urinib ko‘ring");
    } catch (Exception e) {
      throw new ApiError(503, "Guruhlar ro‘yxatini olish imkoni bo‘lmadi. Userbot ulanishini tekshiring");
    }
  }

  @Override
  public List<Map<String, Object>> searchGroups(String query) {
    var telegram = client;
    if (telegram == null || me == 0) throw new ApiError(503, "Userbot hali ulanmagan");
    try {
      if (query.matches("@[A-Za-z0-9_]{5,32}")) {
        var chat = telegram.send(new TdApi.SearchPublicChat(query.substring(1))).get(8, TimeUnit.SECONDS);
        var group = currentGroup(telegram, chat).get(6, TimeUnit.SECONDS);
        return group == null ? List.of() : List.of(group);
      }
      var local = telegram.send(new TdApi.SearchChats(query, null, 50))
          .completeOnTimeout(new TdApi.Chats(), 3, TimeUnit.SECONDS)
          .exceptionally(error -> new TdApi.Chats());
      var ids = new LinkedHashSet<Long>();
      try {
        var remote = telegram.send(new TdApi.SearchChatsOnServer(query, null, 50)).get(8, TimeUnit.SECONDS);
        for (long id : remote.chatIds) ids.add(id);
      } catch (ExecutionException | TimeoutException error) {
        var cached = local.get();
        if (cached.chatIds == null || cached.chatIds.length == 0) throw error;
      }
      var cached = local.get();
      if (cached.chatIds != null) for (long id : cached.chatIds) ids.add(id);
      var matches = ids.stream().map(id -> telegram.send(new TdApi.GetChat(id))
          .thenCompose(chat -> currentGroup(telegram, chat))
          .completeOnTimeout(null, 6, TimeUnit.SECONDS)
          .exceptionally(error -> null)).toList();
      CompletableFuture.allOf(matches.toArray(CompletableFuture[]::new)).get(7, TimeUnit.SECONDS);
      return matches.stream().map(CompletableFuture::join).filter(Objects::nonNull)
          .sorted(Comparator.comparing(group -> group.get("title").toString(), String.CASE_INSENSITIVE_ORDER))
          .toList();
    } catch (InterruptedException error) {
      Thread.currentThread().interrupt();
      throw new ApiError(503, "Guruhlarni qidirish to‘xtatildi. Qayta urinib ko‘ring");
    } catch (ExecutionException | TimeoutException error) {
      throw new ApiError(503, "Telegram’dan guruhlarni qidirib bo‘lmadi. Qayta urinib ko‘ring");
    }
  }

  private CompletableFuture<Map<String, Object>> currentGroup(SimpleTelegramClient telegram, TdApi.Chat chat) {
    CompletableFuture<TdApi.ChatMemberStatus> status;
    if (chat.type instanceof TdApi.ChatTypeBasicGroup basic) {
      status = telegram.send(new TdApi.GetBasicGroup(basic.basicGroupId)).thenApply(group -> group.status);
    } else if (chat.type instanceof TdApi.ChatTypeSupergroup supergroup && !supergroup.isChannel) {
      status = telegram.send(new TdApi.GetSupergroup(supergroup.supergroupId)).thenApply(group -> group.status);
    } else {
      return CompletableFuture.completedFuture(null);
    }
    return status.thenApply(member -> isMember(member) ? Map.of("chatId", chat.id, "title", chat.title) : null);
  }

  private static boolean isMember(TdApi.ChatMemberStatus status) {
    return status instanceof TdApi.ChatMemberStatusMember
        || status instanceof TdApi.ChatMemberStatusAdministrator
        || status instanceof TdApi.ChatMemberStatusCreator creator && creator.isMember
        || status instanceof TdApi.ChatMemberStatusRestricted restricted && restricted.isMember;
  }

  public Map<String, Object> verify(long chat) {
    if (client == null || me == 0)
      throw new SourceAccess.Failure(SourceAccess.Kind.TEMPORARY, "NOT_CONNECTED", "Userbot hali Telegram’ga ulanmagan.", 30);
    try {
      var group = client.send(new TdApi.GetChat(chat)).get(20, TimeUnit.SECONDS);
      if (!(group.type instanceof TdApi.ChatTypeBasicGroup)
          && !(group.type instanceof TdApi.ChatTypeSupergroup sg && !sg.isChannel))
        throw new SourceAccess.Failure(SourceAccess.Kind.INVALID_SOURCE, "NOT_A_GROUP", "Manba sifatida Telegram guruhini tanlang.", 0);
      var member =
          client
              .send(new TdApi.GetChatMember(chat, new TdApi.MessageSenderUser(me)))
              .get(20, TimeUnit.SECONDS);
      if (!isMember(member.status)) {
        boolean banned = member.status instanceof TdApi.ChatMemberStatusBanned;
        throw new SourceAccess.Failure(SourceAccess.Kind.NOT_MEMBER, banned ? "BANNED" : "NOT_MEMBER",
            banned ? "Userbot ushbu guruhdan chetlatilgan. Guruh administratori ruxsati kerak."
                : "Userbot guruhga a’zo emas. Akkauntni guruhga qayta qo‘shing.", 0);
      }
      return Map.of("title", group.title, "chatId", chat);
    } catch (SourceAccess.Failure e) {
      throw e;
    } catch (Exception e) {
      if (e instanceof InterruptedException) Thread.currentThread().interrupt();
      throw sourceFailure(e);
    }
  }

  static SourceAccess.Failure sourceFailure(Throwable error) {
    while ((error instanceof ExecutionException || error instanceof CompletionException) && error.getCause() != null)
      error = error.getCause();
    if (error instanceof SourceAccess.Failure failure) return failure;
    if (error instanceof TimeoutException)
      return new SourceAccess.Failure(SourceAccess.Kind.TEMPORARY, "TIMEOUT",
          "Telegram tekshiruvga vaqtida javob bermadi. Qayta uriniladi.", 30);
    if (error instanceof TelegramError failure)
      return SourceAccess.telegramFailure(failure.getErrorCode(), failure.getErrorMessage());
    return new SourceAccess.Failure(SourceAccess.Kind.TEMPORARY, error.getClass().getSimpleName(),
        "Guruhni tekshirish yakunlanmadi. Sabab — " + error.getClass().getSimpleName() + ".", 30);
  }

  @Scheduled(fixedDelay = 30000)
  public void maintenance() {
    if (client == null || me == 0 || stopped) return;
    db.update("update accounts set state=?,last_seen=now() where id=1", state);
    if (!state.equals("ConnectionStateReady")) {
      sourceAccess.connectionUnavailable(state);
      return;
    }
    if (state.equals("ConnectionStateReady") && recoveryNeeded && !recovering) {
      recovering = true;
      if (!submit(
          () -> {
            try {
              long generation = gapGeneration.get();
              boolean complete = recover();
              recoveryNeeded = !complete || gapGeneration.get() != generation;
              if (!recoveryNeeded) alerts.resolve("ingest_recovery");
            } finally {
              recovering = false;
            }
          })) recovering = false;
    }
  }

  private boolean recover() {
    boolean complete = true;
    // Restricted technical recovery: never earlier than an enabled monitoring period.
    for (var source :
        db.rows(
            "select s.chat_id,min(p.started_at) as floor from sources s join monitoring p on"
                + " p.chat_id=s.chat_id where s.enabled"
                + " and (s.access_retry_at is null or s.access_retry_at<=now()) group by s.chat_id")) {
      long chat = Db.num(source.get("chat_id"));
      try {
        verify(chat);
      } catch (SourceAccess.Failure e) {
        sourceAccess.failed(chat, e);
        if (e.kind == SourceAccess.Kind.TEMPORARY) complete = false;
        continue;
      }
      Instant floor = ((Timestamp) source.get("floor")).toInstant();
      // Durable watermark is written only after an entire bounded recovery scan succeeds.
      var watermark = db.rows("select value from settings where key=?", "recovery_" + chat);
      if (!watermark.isEmpty()) {
        Instant value = Instant.parse((String) watermark.getFirst().get("value"));
        if (value.isAfter(floor)) floor = value;
      }
      Instant scanStarted = Instant.now();
      long cursor = 0;
      boolean reached = false;
      boolean historyFailed = false;
      for (int page = 0; page < 10000 && !reached; page++) {
        try {
          var batch =
              client
                  .send(new TdApi.GetChatHistory(chat, cursor, 0, 100, false))
                  .get(30, TimeUnit.SECONDS);
          if (batch.messages.length == 0) {
            reached = true;
            break;
          }
          long previous = cursor;
          for (var message : batch.messages) {
            cursor = message.id;
            if (Instant.ofEpochSecond(message.date).isBefore(floor)) {
              reached = true;
              break;
            }
            receive(message, message.editDate > 0);
          }
          if (cursor == previous) throw new IllegalStateException("Recovery did not advance");
        } catch (Exception e) {
          var failure = sourceFailure(e);
          sourceAccess.failed(chat, new SourceAccess.Failure(failure.kind, "RECOVERY_" + failure.code,
              failure.getMessage(), failure.retrySeconds));
          complete = false;
          historyFailed = true;
          break;
        }
      }
      if (historyFailed) continue;
      if (!reached) {
        sourceAccess.failed(chat, new SourceAccess.Failure(SourceAccess.Kind.TEMPORARY, "RECOVERY_PAGE_BOUND",
            "Uzilishdagi xabarlarni tiklash bir urinishda tugamadi. Davom ettiriladi.", 300));
        complete = false;
        continue;
      }
      // Re-read known retained messages for latest edits only. Missing intermediate edit versions
      // remain a Telegram limitation.
      for (var known :
          db.rows(
              "select message_id from messages where chat_id=? and category in"
                  + " ('CUSTOMER_REQUEST','UNCERTAIN') and not deleted order by received_at desc"
                  + " limit 1000",
              chat)) if (!edit(chat, Db.num(known.get("message_id")))) complete = false;
      db.update(
          "insert into settings(key,value) values (?,?) on conflict(key) do update set"
              + " value=excluded.value",
          "recovery_" + chat,
          scanStarted.toString());
      alerts.resolve("recovery_" + chat);
      sourceAccess.verified(chat, true);
    }
    return complete && db.count("select count(*) from sources where enabled and access='TEMPORARY'") == 0;
  }

  @Scheduled(fixedDelay = 30000)
  public void sourceHealth() {
    if (client == null || me == 0 || recovering || !state.equals("ConnectionStateReady")) return;
    for (var row :
        db.rows(
            "select chat_id from sources where enabled"
                + " and (access_retry_at is null or access_retry_at<=now())"
                + " order by access_checked_at nulls first limit 5")) {
      long chat = Db.num(row.get("chat_id"));
      try {
        verify(chat);
        if (sourceAccess.verified(chat, false)) markRecovery();
      } catch (SourceAccess.Failure e) {
        sourceAccess.failed(chat, e);
        if (e.kind == SourceAccess.Kind.TEMPORARY) markRecovery();
      }
    }
  }

  public Map<String, Object> status() {
    return Map.of(
        "state",
        state,
        "recoveryNeeded",
        recoveryNeeded,
        "recovering",
        recovering,
        "configured",
        true);
  }

  public void reconnect() {
    if (recovering) throw new ApiError(409, "Tiklash davom etmoqda");
    markRecovery();
    Thread.ofPlatform()
        .name("tdlight-reconnect")
        .start(
            () -> {
              try {
                if (client != null) client.close();
              } catch (Exception ignored) {
              }
              client = null;
              me = 0;
              start();
            });
  }

  @PreDestroy
  public void close() {
    stopped = true;
    worker.shutdownNow();
    try {
      if (client != null) client.close();
      if (factory != null) factory.close();
    } catch (Exception ignored) {
    }
  }

  private void markRecovery() {
    gapGeneration.incrementAndGet();
    recoveryNeeded = true;
  }

  private static String required(String key) {
    String value = System.getenv(key);
    if (value == null || value.isBlank())
      throw new IllegalStateException("Missing local setting " + key);
    return value;
  }
}
