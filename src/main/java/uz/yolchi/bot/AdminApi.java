package uz.yolchi.bot;

import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.HttpServletRequest;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class AdminApi {
  private static final String REVIEWABLE_DELIVERY = "d.state in ('UNKNOWN','BLOCKED_PERMISSION','FAILED')";
  private final Db db;
  private final Auth auth;
  private final Pipeline pipeline;
  private final PayloadVault vault;
  private final BotApi bot;
  private final TransactionTemplate tx;
  private final Classifier classifier;
  private final ObjectMapper json;
  private final ObjectProvider<UserbotGateway> gateway;
  private final Alerts alerts;
  private final FilterStatistics filterStatistics;
  private final ClassificationSamples samples;

  public AdminApi(
      Db db,
      Auth auth,
      Pipeline pipeline,
      PayloadVault vault,
      BotApi bot,
      TransactionTemplate tx,
      Classifier classifier,
      ObjectMapper json,
      ObjectProvider<UserbotGateway> gateway,
      Alerts alerts, FilterStatistics filterStatistics, ClassificationSamples samples) {
    this.db = db;
    this.auth = auth;
    this.pipeline = pipeline;
    this.vault = vault;
    this.bot = bot;
    this.tx = tx;
    this.classifier = classifier;
    this.json = json;
    this.gateway = gateway;
    this.alerts = alerts;
    this.filterStatistics = filterStatistics;
    this.samples = samples;
  }

  public record Login(String initData) {}

  @PostMapping("/auth")
  Object login(@RequestBody Login login) {
    return auth.login(login.initData);
  }

  @GetMapping("/me")
  Object me(HttpServletRequest r) {
    return auth.require(r, "read");
  }

  @PostMapping("/logout")
  void logout(HttpServletRequest r) {
    auth.require(r, "read");
    db.update(
        "delete from sessions where token_hash=?",
        Auth.hash(r.getHeader("Authorization").substring(7)));
  }

  @GetMapping("/dashboard")
  Object dashboard(HttpServletRequest r) {
    var actor = auth.require(r, "dashboard");
    var result = new LinkedHashMap<String, Object>();
    result.put("sources", db.count("select count(*) from sources"));
    result.put("activeSources", db.count("select count(*) from sources where enabled"));
    result.put("requests", db.count("select count(*) from requests"));
    result.put("reviews", db.count("select count(*) from reviews where state='PENDING'"));
    result.put(
        "queue",
        db.count(
            "select count(*) from deliveries where state in"
                + " ('PENDING','SENDING','RETRY_WAIT','BLOCKED_PERMISSION','UNKNOWN')"));
    result.put(
        "categories",
        db.rows(
            "select category,count(*) as count from messages where received_at>now()-interval '24"
                + " hours' group by category"));
    result.put(
        "deliveries", db.rows("select state,count(*) as count from deliveries group by state"));
    result.put(
        "duplicates",
        db.count(
            "select greatest((select count(*) from request_sources)-(select count(*) from"
                + " requests),0)"));
    if (actor.superadmin()) {
      result.put("alerts", db.rows(
          "select id,summary,updated_at from alerts where active order by updated_at desc,id desc limit 10"));
    }
    result.put("filterStats", filterStatistics.summary());
    result.put("telegramConfigured", bot.configured());
    return result;
  }

  @GetMapping("/{collection}")
  Object list(
      HttpServletRequest r,
      @PathVariable String collection,
      @RequestParam(defaultValue = "0") int offset,
      @RequestParam(defaultValue = "") String date,
      @RequestParam(defaultValue = "") String fromTime,
      @RequestParam(defaultValue = "") String toTime,
      @RequestParam(defaultValue = "") String from,
      @RequestParam(defaultValue = "") String to,
      @RequestParam(defaultValue = "") String deliveryState) {
    if (offset < 0 || offset > 1000000) throw new ApiError(400, "Sahifa noto‘g‘ri");
    String permission =
        switch (collection) {
          case "reviews", "requests", "regions", "routes" -> "read";
          case "settings" -> "destinations";
          case "team", "accounts", "alerts", "audit" -> "super";
          default -> "admin";
        };
    auth.require(r, permission);
    var auditRange = collection.equals("audit") ? auditRange(date, fromTime, toTime, from, to) : List.of();
    boolean filterDelivery = collection.equals("deliveries") && !deliveryState.isBlank();
    boolean reviewFilter = filterDelivery && deliveryState.equals("REVIEW");
    if (filterDelivery && !reviewFilter && !Set.of("UNKNOWN", "FAILED").contains(deliveryState))
      throw new ApiError(400, "Yuborish holatini tekshiring");
    String sql =
        switch (collection) {
          case "sources" ->
              "select s.*,r.title as route_title from sources s left join routes r on"
                  + " r.id=s.route_id order by s.title";
          case "routes" ->
              "select r.*,a.name as origin,b.name as destination_name from routes r join regions a"
                  + " on a.id=r.a join regions b on b.id=r.b order by r.id";
          case "regions" ->
              "select r.*,p.name as parent_name from regions r left join regions p on"
                  + " p.id=r.parent_id order by r.name";
          case "reviews" ->
              "select"
                  + " m.id,m.payload,m.payload_key,m.chat_id,m.revision,m.category,m.classification_reason,m.received_at,s.title"
                  + " as source,r.created_at,coalesce((select string_agg(l.label,', ') from"
                  + " review_labels l where l.message_id=m.id),'') as labels from reviews r join"
                  + " messages m on m.id=r.message_id join sources s on s.chat_id=m.chat_id where"
                  + " r.state='PENDING' order by r.created_at";
          case "filterchecks" ->
              "select a.message_id as id,a.revision,a.predicted_category,a.predicted_reason,a.payload,a.payload_key,a.created_at,a.expires_at,s.title as source"
                  + " from classification_samples a join messages m on m.id=a.message_id and m.revision=a.revision"
                  + " join sources s on s.chat_id=m.chat_id where not m.deleted and a.expires_at>now() order by a.created_at desc";
          case "requests" ->
              "select r.*,a.name as origin_name,b.name as destination_name,m.id as"
                  + " message_key,m.payload,m.payload_key from requests r join messages m on"
                  + " m.id=r.latest_message left join regions a on a.id=r.origin left join regions"
                  + " b on b.id=r.destination order by r.created_at desc";
          case "deliveries" ->
              "select"
                  + " d.id,d.request_id,d.route_id,d.chat_id,d.kind,d.revision,d.part,d.state,d.due_at,d.created_at,d.attempted_at,d.telegram_message_id,d.error,d.attempts,d.version,"
                  + " coalesce(original.payload,d.body) as payload,case when original.payload is not null then original.payload_key else d.payload_key end as payload_key,"
                  + recipientLabel("d.chat_id") + " as recipient_label, blocked.id as blocked_by,"
                  + " blocked.blocker_state, case when d.state in ('PENDING','RETRY_WAIT') then"
                  + " greatest(d.due_at,(select value::timestamptz from settings where key='global_pause_until')) end as waiting_until"
                  + " from deliveries d left join requests request on request.id=d.request_id"
                  + " left join messages original on original.id=request.latest_message"
                  + " left join lateral (select prior.id,prior.state as blocker_state from deliveries prior where"
                  + " d.state in ('PENDING','RETRY_WAIT') and " + Publisher.PRIOR_BLOCKS
                  + " order by prior.part,prior.created_at,prior.id limit 1) blocked on true"
                  + (reviewFilter ? " where " + REVIEWABLE_DELIVERY : filterDelivery ? " where d.state=?" : "")
                  + " order by case when " + REVIEWABLE_DELIVERY + " then 0 else 1 end,d.created_at desc,d.id desc";
          case "queues" ->
              "select q.*, " + recipientLabel("q.chat_id") + " as recipient_label from"
                  + " (select chat_id,state,count(*) as count,min(created_at) as oldest,min(due_at) as"
                  + " next_attempt from deliveries where state not in ('SENT','CANCELLED') group by"
                  + " chat_id,state) q order by oldest";
          case "team" -> "select * from team order by created_at";
          case "accounts" -> "select * from accounts order by id";
          case "alerts" ->
              "select a.*,(select count(*) from alert_receipts ar join deliveries d on"
                  + " d.id=ar.delivery_id where ar.alert_id=a.id and d.state not in ('SENT','CANCELLED')) as"
                  + " undelivered from alerts a order by updated_at desc";
          case "audit" -> auditList(!auditRange.isEmpty());
          case "settings" ->
              "select key,value,case when key='fallback' then nullif((select value from settings"
                  + " where key='fallback_title'),'') end as title from settings where key in"
                  + " ('fallback','per_group_per_minute','global_per_second') order by key";
          case "rules" ->
              "select id,name,rules::text,active,validated,created_at from rule_sets order by active desc,id desc";
          default -> throw new ApiError(404, "Sahifa topilmadi");
        };
    var args = new ArrayList<Object>(auditRange);
    if (filterDelivery && !reviewFilter) args.add(deliveryState);
    args.add(offset);
    var rows = db.rows(sql + " limit 100 offset ?", args.toArray());
    for (var row : rows)
      if (row.containsKey("payload")) {
        Object key = row.remove("payload_key");
        var payload = (byte[]) row.remove("payload");
        try { row.put("text", vault.open((UUID) key, payload)); }
        catch (ApiError unavailable) {
          if (!collection.equals("deliveries")) throw unavailable;
          row.put("text", null);
        }
      }
    return Map.of("items", rows, "offset", offset, "hasMore", rows.size() == 100);
  }

  private String recipientLabel(String chat) {
    return "case when " + chat + "=" + auth.owner() + " then 'Egasi' when " + chat + " > 0 then"
        + " coalesce((select coalesce(nullif(t.display_name,''),'@'||nullif(t.username,'')) from team t where t.user_id="
        + chat + "),'Shaxsiy chat') else coalesce("
        + " (select nullif(r.title,'') from routes r where r.destination=" + chat + " order by r.id limit 1),"
        + " (select nullif(s.title,'') from sources s where s.chat_id=" + chat + "),"
        + " (select coalesce(nullif(title.value,''),'Zaxira guruhi') from settings f join settings title"
        + " on title.key='fallback_title' where f.key='fallback' and f.value=" + chat + "::text),"
        + " 'Nomi saqlanmagan guruh') end";
  }

  private List<OffsetDateTime> auditRange(String date, String fromTime, String toTime, String from, String to) {
    var zone = ZoneId.of("Asia/Tashkent");
    try {
      if (!from.isBlank() || !to.isBlank()) {
        boolean throughNow = to.equals("now");
        if (!from.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}")
            || (!throughNow && !to.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}")))
          throw new DateTimeException("Invalid date or time precision");
        var start = LocalDateTime.parse(from).atZone(zone).toOffsetDateTime();
        var end = throughNow ? OffsetDateTime.now(zone) : LocalDateTime.parse(to).atZone(zone).toOffsetDateTime();
        if (start.getYear() < 1 || end.getYear() < 1) throw new DateTimeException("Invalid year");
        if (!start.isBefore(end)) throw new ApiError(400, "Tugash vaqti boshlanishdan keyin bo‘lishi kerak");
        return List.of(start, end);
      }
      if (date.isBlank() && fromTime.isBlank() && toTime.isBlank()) return List.of();
      var day = LocalDate.parse(date);
      if (day.getYear() < 1 || day.getYear() > 9999) throw new DateTimeException("Invalid year");
      if ((!fromTime.isBlank() && !fromTime.matches("[0-9]{2}:[0-9]{2}"))
          || (!toTime.isBlank() && !toTime.matches("[0-9]{2}:[0-9]{2}")))
        throw new DateTimeException("Invalid time precision");
      var start = day.atTime(fromTime.isBlank() ? LocalTime.MIN : LocalTime.parse(fromTime));
      var end = toTime.isBlank() ? day.plusDays(1).atStartOfDay() : day.atTime(LocalTime.parse(toTime)).plusMinutes(1);
      if (!start.isBefore(end)) throw new ApiError(400, "Boshlanish vaqti tugash vaqtidan keyin bo‘lmasligi kerak");
      return List.of(start.atZone(zone).toOffsetDateTime(), end.atZone(zone).toOffsetDateTime());
    } catch (DateTimeException e) {
      throw new ApiError(400, "Sana va vaqtni to‘g‘ri tanlang");
    }
  }

  private String auditList(boolean filtered) {
    return """
        select a.id,a.action,a.created_at,
          case when a.actor=%d then 'Egasi' else coalesce(nullif(t.display_name,''),
            '@'||nullif(t.username,''),case t.role when 'SUPERADMIN' then 'Super admin'
            when 'ADMIN' then 'Admin' when 'MODERATOR' then 'Moderator' end,'Sobiq jamoa a’zosi') end as actor_label,
          case
            when a.action in ('MONITORING_ON','MONITORING_OFF','SOURCE_SAVE') then
              coalesce((select title from sources s where s.chat_id::text=a.target),
                (select coalesce(nullif(title.value,''),'Zaxira guruhi') from settings f join settings title
                 on title.key='fallback_title' where f.key='fallback' and f.value=a.target),'Manba guruhi')
            when a.action in ('ROUTE_CREATE','DESTINATION_REPLACE') then
              coalesce((select x.name||' ↔ '||y.name from routes r join regions x on x.id=r.a
                join regions y on y.id=r.b where r.id::text=a.target),'Yo‘nalish')
            when a.action in ('REGION_CREATE','REGION_EDIT') then
              coalesce((select r.name from regions r where r.id::text=a.target),'Hudud')
            when a.action='REGION_DELETE' then a.target
            when a.action='TEAM_CHANGE' then coalesce((select coalesce(nullif(u.display_name,''),
              '@'||nullif(u.username,'')) from team u where u.user_id::text=a.target),'Jamoa a’zosi')
            when a.action='SETTING_CHANGE' then case a.target when 'fallback' then 'Zaxira guruhi'
              when 'global_per_second' then 'Umumiy yuborish limiti'
              when 'per_group_per_minute' then 'Bir guruhga yuborish limiti' else 'Sozlama' end
            when a.action='USERBOT_RECONNECT' then 'Userbot'
            when left(a.action,7)='REVIEW_' then 'Mijoz xabari'
            when left(a.action,9)='DELIVERY_' then 'Yuborish navbati'
            when left(a.action,5)='RULE_' then 'Filtr qoidalari'
            else 'Boshqaruv' end as target_label
        from audit a left join team t on t.user_id=a.actor
        """.formatted(auth.owner())
        + (filtered ? " where a.created_at>=? and a.created_at<?" : "") + " order by a.id desc";
  }

  @GetMapping("/requests/{id}")
  Object detail(HttpServletRequest r, @PathVariable UUID id) {
    auth.require(r, "read");
    var request = db.one("select * from requests where id=?", id);
    return Map.of(
        "request",
        request,
        "sources",
        requestSources(id),
        "deliveries",
        db.rows(
            "select id,chat_id,kind,part,state,error,telegram_message_id," + recipientLabel("d.chat_id")
                + " as recipient_label from deliveries d where request_id=? order by created_at,part",
            id));
  }

  private List<Map<String, Object>> requestSources(UUID id) {
    var sources =
        db.rows(
            "select"
                + " m.id,m.chat_id,m.message_id,m.revision,m.sent_at,m.category,m.classification_reason,m.payload,m.payload_key,m.source_link,m.deleted,s.title,not exists(select 1 from filter_feedback f where f.message_id=m.id and f.revision=m.revision) as can_correct"
                + " from request_sources rs join messages m on m.id=rs.message_id join sources s on"
                + " s.chat_id=m.chat_id where rs.request_id=?",
            id);
    for (var m : sources) {
      m.put("text", vault.open((UUID) m.remove("payload_key"), (byte[]) m.remove("payload")));
      var versions =
          db.rows(
              "select revision,payload,payload_key,category,created_at from revisions where"
                  + " message_id=? order by revision",
              m.get("id"));
      for (var v : versions)
        v.put("text", vault.open((UUID) v.remove("payload_key"), (byte[]) v.remove("payload")));
      m.put("revisions", versions);
    }
    return sources;
  }

  @GetMapping("/sources/{id}/periods")
  Object periods(HttpServletRequest r, @PathVariable long id) {
    auth.require(r, "admin");
    return db.rows(
        "select * from monitoring where chat_id=? order by started_at desc limit 100", id);
  }

  @GetMapping("/telegram/groups")
  Object telegramGroups(HttpServletRequest r) {
    auth.require(r, "admin");
    var g = gateway.getIfAvailable();
    if (g == null) throw new ApiError(503, "Userbot ulanishi hali sozlanmagan");
    return Map.of("items", g.groups());
  }

  @GetMapping("/telegram/source-groups")
  Object sourceGroups(HttpServletRequest r, @RequestParam(defaultValue = "") String q) {
    auth.require(r, "admin");
    String query = q.strip();
    if (query.length() > 128)
      throw new ApiError(400, "Guruh nomi 128 ta belgidan oshmasligi kerak");
    var g = gateway.getIfAvailable();
    if (g == null) throw new ApiError(503, "Userbot ulanishi hali sozlanmagan");
    var registered = new HashSet<Long>();
    for (var source : db.rows("select chat_id from sources"))
      registered.add(Db.num(source.get("chat_id")));
    var groups = query.isEmpty() ? g.groups() : g.searchGroups(query);
    return Map.of("items", groups.stream()
        .filter(group -> !registered.contains(Db.num(group.get("chatId")))).toList());
  }

  @GetMapping("/telegram/picks/{kind}")
  Object telegramPick(HttpServletRequest r, @PathVariable String kind) {
    var picker = switch (kind) {
      case "person" -> TelegramPicker.PERSON;
      case "destination" -> TelegramPicker.DESTINATION;
      default -> throw new ApiError(404, "Tanlov mavjud emas");
    };
    var actor = auth.require(r, picker.permission);
    return Map.of("items", db.rows("select choice_id as id,title,username from telegram_picks"
        + " where actor_id=? and kind=?", actor.id(), kind), "botUsername", bot.username());
  }

  public record Source(long chatId, Long routeId, long accountId) {}

  @PostMapping("/sources")
  Object source(HttpServletRequest r, @RequestBody Source b) {
    var a = auth.require(r, "admin");
    if (b.accountId != 1) throw new ApiError(422, "Hozir asosiy Userbot akkauntidan foydalaning");
    UserbotGateway g = gateway.getIfAvailable();
    if (g == null) throw new ApiError(503, "Userbot ulanishi hali sozlanmagan");
    var details = g.verify(b.chatId);
    tx.executeWithoutResult(
        s -> {
          db.update(
              "insert into sources(chat_id,title,account_id,route_id,username,access) values"
                  + " (?,?,?,?,?,'OK') on conflict(chat_id) do update set"
                  + " title=excluded.title,route_id=excluded.route_id,username=excluded.username",
              b.chatId,
              details.get("title"),
              b.accountId,
              b.routeId,
              details.get("username"));
          db.audit(a.id(), "SOURCE_SAVE", b.chatId);
        });
    return Map.of("ok", true);
  }

  public record Toggle(boolean enabled) {}

  @PostMapping("/sources/{id}/monitoring")
  void monitor(HttpServletRequest r, @PathVariable long id, @RequestBody Toggle b) {
    var a = auth.require(r, "admin");
    if (b.enabled) {
      var g = gateway.getIfAvailable();
      if (g == null) throw new ApiError(503, "Userbot ulanmagan");
      g.verify(id);
    }
    tx.executeWithoutResult(
        s -> {
          var source = db.one("select * from sources where chat_id=? for update", id);
          if ((boolean) source.get("enabled") == b.enabled) return;
          db.update("update sources set enabled=? where chat_id=?", b.enabled, id);
          if (b.enabled) db.update("insert into monitoring(chat_id) values (?)", id);
          else
            db.update(
                "update monitoring set stopped_at=now() where chat_id=? and stopped_at is null",
                id);
          db.audit(a.id(), b.enabled ? "MONITORING_ON" : "MONITORING_OFF", id);
        });
  }

  public record Route(long a, long b, long destination) {}

  @PostMapping("/routes")
  Object route(HttpServletRequest r, @RequestBody Route b) {
    var a = auth.require(r, "destinations");
    if (b.a == b.b) throw new ApiError(400, "Ikki xil hudud tanlang");
    long left = Math.min(b.a, b.b), right = Math.max(b.a, b.b);
    var existing = db.rows("select title,destination from routes where a=? and b=?", left, right);
    if (!existing.isEmpty())
      throw new ApiError(409, "Bu yo‘nalish mavjud: " + existing.getFirst().get("title"));
    String title = bot.verifyDestination(b.destination);
    return tx.execute(
        s -> {
          var saved =
              db.one(
                  "insert into routes(a,b,destination,title,access) values (?,?,?,?,'OK') returning"
                      + " *",
                  left,
                  right,
                  b.destination,
                  title);
          db.audit(a.id(), "ROUTE_CREATE", saved.get("id"));
          return saved;
        });
  }

  public record Destination(long chatId, long version) {}

  @PutMapping("/routes/{id}/destination")
  void destination(HttpServletRequest r, @PathVariable long id, @RequestBody Destination b) {
    var a = auth.require(r, "destinations");
    String title = bot.verifyDestination(b.chatId);
    tx.executeWithoutResult(
        s -> {
          var old = db.one("select * from routes where id=? for update", id);
          if (Db.num(old.get("version")) != b.version)
            throw new ApiError(409, "Yo‘nalish o‘zgargan. Yangilang");
          pipeline.replaceDestination(id, b.chatId);
          db.update(
              "update routes set destination=?,title=?,access='OK',version=version+1 where id=?",
              b.chatId,
              title,
              id);
          db.audit(a.id(), "DESTINATION_REPLACE", id);
        });
  }

  public record Region(String name, Long parentId, String aliases) {}

  @PostMapping("/regions")
  Object region(HttpServletRequest r, @RequestBody Region b) {
    return saveRegion(auth.require(r, "admin"), null, b);
  }

  @PutMapping("/regions/{id}")
  Object editRegion(HttpServletRequest r, @PathVariable long id, @RequestBody Region b) {
    return saveRegion(auth.require(r, "admin"), id, b);
  }

  private Object saveRegion(Auth.Actor actor, Long id, Region b) {
    String name = bounded(b.name, 100);
    String aliases = b.aliases == null || b.aliases.isBlank() ? "" : bounded(b.aliases, 1000);
    Set<String> names = regionNames(name, aliases);
    var saved = tx.execute(s -> {
      db.jdbc.queryForObject("select pg_advisory_xact_lock(91234566)", Object.class);
      var regions = new HashMap<Long, Map<String, Object>>();
      for (var row : db.rows("select * from regions")) regions.put(Db.num(row.get("id")), row);
      if (id != null && !regions.containsKey(id)) throw new ApiError(404, "Hudud topilmadi");
      Long parent = b.parentId;
      var seen = new HashSet<Long>();
      while (parent != null) {
        if (parent.equals(id) || !seen.add(parent))
          throw new ApiError(400, "Hududni o‘ziga yoki o‘ziga tegishli hududga bog‘lab bo‘lmaydi");
        var row = regions.get(parent);
        if (row == null) throw new ApiError(400, "Tegishli viloyat topilmadi");
        parent = (Long) row.get("parent_id");
      }
      for (var entry : regions.entrySet()) {
        if (entry.getKey().equals(id)) continue;
        var row = entry.getValue();
        if (!Collections.disjoint(names, regionNames((String) row.get("name"), (String) row.get("aliases"))))
          throw new ApiError(409, "Nom yoki yozilish varianti «" + row.get("name") + "» hududida bor");
      }
      var row = id == null
          ? db.one("insert into regions(name,parent_id,aliases) values (?,?,?) returning *", name, b.parentId, aliases)
          : db.one("update regions set name=?,parent_id=?,aliases=? where id=? returning *", name, b.parentId, aliases, id);
      db.audit(actor.id(), id == null ? "REGION_CREATE" : "REGION_EDIT", row.get("id"));
      return row;
    });
    classifier.refresh();
    return saved;
  }

  private Set<String> regionNames(String name, String aliases) {
    var result = new HashSet<String>();
    result.add(Classifier.normalize(name));
    for (String alias : aliases.split(",")) result.add(Classifier.normalize(alias));
    result.remove("");
    if (result.isEmpty()) throw new ApiError(400, "Hudud nomini kiriting");
    return result;
  }

  @DeleteMapping("/regions/{id}")
  void deleteRegion(HttpServletRequest r, @PathVariable long id) {
    var actor = auth.require(r, "super");
    try {
      tx.executeWithoutResult(s -> {
        db.jdbc.queryForObject("select pg_advisory_xact_lock(91234566)", Object.class);
        var row = db.one("delete from regions where id=? returning name", id);
        db.audit(actor.id(), "REGION_DELETE", row.get("name"));
      });
    } catch (DataIntegrityViolationException e) {
      throw new ApiError(409, "Bu hudud yo‘nalish, so‘rov yoki boshqa hududga bog‘langan");
    }
    classifier.refresh();
  }

  public record Review(
      long revision, boolean approve, Long routeId, List<Pipeline.ManualTrip> trips, String category) {}

  @PostMapping("/reviews/{id}/decision")
  void review(HttpServletRequest r, @PathVariable UUID id, @RequestBody Review b) {
    pipeline.review(id, b.revision, b.approve, b.routeId, b.trips, auth.require(r, "review"), b.category);
  }

  public record Correction(long revision,String category) {}
  @PostMapping("/messages/{id}/classification")
  void correctClassification(HttpServletRequest r,@PathVariable UUID id,@RequestBody Correction correction) {
    pipeline.correct(id,correction.revision,correction.category,auth.require(r,"review"));
  }

  public record Label(String label) {}

  @PostMapping("/reviews/{id}/label")
  void label(HttpServletRequest r, @PathVariable UUID id, @RequestBody Label b) {
    var a = auth.require(r, "read");
    if (!Set.of("CUSTOMER", "DRIVER", "SPAM", "OTHER", "CHECK_ROUTE").contains(b.label))
      throw new ApiError(400, "Belgi noto‘g‘ri");
    db.update(
        "insert into review_labels(message_id,user_id,label) values (?,?,?)", id, a.id(), b.label);
    db.audit(a.id(), "REVIEW_LABEL", id);
  }

  @GetMapping("/reviews/{id}/labels")
  Object labels(HttpServletRequest r, @PathVariable UUID id) {
    auth.require(r, "read");
    return db.rows("select * from review_labels where message_id=? order by created_at", id);
  }

  public record Team(long userId, String role, boolean active, boolean manageDestinations) {}

  @PostMapping("/team")
  void team(HttpServletRequest r, @RequestBody Team b) {
    var a = auth.require(r, "super");
    if (b.userId <= 0
        || b.userId == auth.owner()
        || !Set.of("SUPERADMIN", "ADMIN", "MODERATOR").contains(b.role))
      throw new ApiError(400, "Jamoa a’zosi va rolini tekshiring");
    tx.executeWithoutResult(
        s -> {
          db.jdbc.queryForObject("select pg_advisory_xact_lock(91234564)", Object.class);
          var old = db.rows("select role from team where user_id=? for update", b.userId);
          if (b.role.equals("SUPERADMIN")
              || !old.isEmpty() && old.getFirst().get("role").equals("SUPERADMIN"))
            a.require("owner");
          db.update(
              "insert into team(user_id,role,active,manage_destinations,display_name,username)"
                  + " values (?,?,?,?,(select title from telegram_picks where actor_id=? and"
                  + " kind='person' and choice_id=?),(select username from telegram_picks where"
                  + " actor_id=? and kind='person' and choice_id=?)) on"
                  + " conflict(user_id) do update set"
                  + " role=excluded.role,active=excluded.active,manage_destinations=excluded.manage_destinations,"
                  + " display_name=coalesce(excluded.display_name,team.display_name),"
                  + " username=case when excluded.display_name is null then team.username else excluded.username end",
              b.userId,
              b.role,
              b.active,
              b.role.equals("ADMIN") && b.manageDestinations,
              a.id(), b.userId, a.id(), b.userId);
          db.update("delete from sessions where user_id=?", b.userId);
          if (!b.active || !b.role.equals("SUPERADMIN"))
            db.update(
                "update deliveries set state='CANCELLED' where chat_id=? and kind='ALERT' and state"
                    + " in ('PENDING','RETRY_WAIT','BLOCKED_PERMISSION')",
                b.userId);
          db.audit(a.id(), "TEAM_CHANGE", b.userId);
        });
  }

  public record Setting(String value) {}

  @PutMapping("/settings/{key}")
  void setting(HttpServletRequest r, @PathVariable String key, @RequestBody Setting b) {
    var a = auth.require(r, key.equals("fallback") ? "destinations" : "super");
    if (!Set.of("fallback", "per_group_per_minute", "global_per_second").contains(key))
      throw new ApiError(400, "Sozlama mavjud emas");
    long n = Long.parseLong(b.value);
    String fallbackTitle = key.equals("fallback") ? bot.verifyDestination(n) : null;
    if (!key.equals("fallback") && (n < 1 || n > (key.equals("per_group_per_minute") ? 20 : 30)))
      throw new ApiError(400, "Limit ruxsat etilgan oraliqda emas");
    tx.executeWithoutResult(
        s -> {
          db.update("update settings set value=? where key=?", b.value, key);
          if (fallbackTitle != null) db.update("update settings set value=? where key='fallback_title'", fallbackTitle);
          db.audit(a.id(), "SETTING_CHANGE", key);
        });
    if (key.equals("fallback")) pipeline.resumeUnconfigured();
  }

  public record Resolve(String action, Long messageId, long version) {}

  @GetMapping("/deliveries/{id}")
  Object deliveryDetail(HttpServletRequest r, @PathVariable UUID id) {
    auth.require(r, "admin");
    var row = db.one("select d.id,d.request_id,d.state,d.version,d.kind,d.created_at,d.error,d.part,d.body,d.payload_key,"
        + recipientLabel("d.chat_id") + " as recipient_label,"
        + " coalesce((select max(p.part)+1 from deliveries p where p.request_id=d.request_id"
        + " and p.chat_id=d.chat_id and p.kind=d.kind and p.revision=d.revision),1) as parts"
        + " from deliveries d where d.id=?", id);
    var body = (byte[]) row.remove("body");
    var key = (UUID) row.remove("payload_key");
    try { row.put("text", vault.open(key, body)); }
    catch (ApiError unavailable) { row.put("text", null); }
    row.put("sources", row.get("request_id") == null ? List.of() : requestSources((UUID) row.get("request_id")));
    return row;
  }

  @PostMapping("/deliveries/{id}/resolve")
  void resolve(HttpServletRequest r, @PathVariable UUID id, @RequestBody Resolve b) {
    var a = auth.require(r, "super");
    tx.executeWithoutResult(
        s -> {
          // Use the same lock order as the notification scan, which can cancel pending notices.
          db.jdbc.queryForObject("select pg_advisory_xact_lock(?)", Object.class, Publisher.NOTIFICATION_LOCK);
          var row = db.one("select * from deliveries where id=? for update", id);
          if (Db.num(row.get("version")) != b.version
              || !Set.of("UNKNOWN", "BLOCKED_PERMISSION", "FAILED").contains(row.get("state")))
            throw new ApiError(409, "Navbat holati o‘zgargan");
          switch (b.action) {
            case "confirmed_sent", "confirmed_seen" -> {
              if (b.action.equals("confirmed_sent") && (b.messageId == null || b.messageId <= 0))
                throw new ApiError(400, "Telegram xabar ID’si kerak");
              db.update(
                  "update deliveries set"
                      + " state='SENT',telegram_message_id=?,error=null,version=version+1 where"
                      + " id=?",
                  b.action.equals("confirmed_seen") ? null : b.messageId,
                  id);
            }
            case "retry_confirmed_unsent" ->
                db.update(
                    "update deliveries set"
                        + " state='PENDING',due_at=now(),error=null,version=version+1 where id=?",
                    id);
            case "cancel" ->
                db.update(
                    "update deliveries set state='CANCELLED',version=version+1 where id=?", id);
            default -> throw new ApiError(400, "Amal noto‘g‘ri");
          }
          db.audit(a.id(), "DELIVERY_" + b.action, id);
          alerts.reconcileDeliveryReviews();
        });
  }

  @PostMapping("/deliveries/resolve-all")
  Object resolveAll(HttpServletRequest request) {
    var actor = auth.require(request, "super");
    return tx.execute(transaction -> {
      db.jdbc.queryForObject("select pg_advisory_xact_lock(?)", Object.class, Publisher.NOTIFICATION_LOCK);
      var result = db.one("""
          with closed as (
            update deliveries set state='CANCELLED',error='OPERATOR_REVIEWED',version=version+1
            where state in ('UNKNOWN','BLOCKED_PERMISSION','FAILED')
            returning id
          ), recorded as (
            insert into audit(actor,action,target)
            select ?,'DELIVERY_reviewed',id::text from closed
            returning id
          )
          select count(*) as resolved from recorded
          """, actor.id());
      alerts.reconcileDeliveryReviews();
      return result;
    });
  }

  public record ClassificationDecision(long revision,String category) {}
  @PostMapping("/filterchecks/{id}/decision")
  void classificationDecision(HttpServletRequest r,@PathVariable UUID id,@RequestBody ClassificationDecision decision) {
    samples.decide(id,decision.revision(),decision.category(),auth.require(r,"admin"));
  }

  public record Rules(String name, Map<String, List<String>> rules) {}

  private static final List<String> RULE_CATEGORIES = List.of("customer", "driver", "cancel", "advertisement", "spam");

  public record RuleAdditions(Map<String, List<String>> rules) {}

  @PostMapping("/rules/check")
  Object checkRules(HttpServletRequest r, @RequestBody RuleAdditions body) {
    auth.require(r, "admin");
    if (body.rules == null || !RULE_CATEGORIES.containsAll(body.rules.keySet()))
      throw new ApiError(400, "Qoida toifasi noto‘g‘ri");
    var active = db.one("select rules::text as rules from rule_sets where active");
    var existing = jsonRead((String) active.get("rules"));
    var categories = new HashMap<String, Set<String>>();
    for (String category : RULE_CATEGORIES)
      for (var phrase : existing.path(category))
        categories.computeIfAbsent(Classifier.normalize(phrase.asText()), k -> new HashSet<>()).add(category);
    var entered = new HashMap<String, Set<String>>();
    for (String category : RULE_CATEGORIES) {
      var list = body.rules.get(category);
      if (list == null) continue;
      if (list.size() > 200) throw new ApiError(400, "Bir toifaga 200 tagacha yangi ibora kiriting");
      for (String raw : list) if (raw != null && !raw.isBlank()) {
        String phrase = bounded(raw, 200);
        entered.computeIfAbsent(Classifier.normalize(phrase), k -> new HashSet<>()).add(category);
      }
    }
    var results = new ArrayList<Map<String, Object>>();
    for (String category : RULE_CATEGORIES) {
      var list = body.rules.get(category);
      if (list == null) continue;
      for (String raw : list) if (raw != null && !raw.isBlank()) {
        String phrase = bounded(raw, 200), normalized = Classifier.normalize(phrase);
        var known = categories.getOrDefault(normalized, Set.of());
        var other = new TreeSet<String>(known); other.addAll(entered.getOrDefault(normalized, Set.of())); other.remove(category);
        String status = !other.isEmpty() ? "OTHER_CATEGORY" : known.contains(category) ? "EXISTS" : "NEW";
        String internal = classifier.preview(phrase, json.createObjectNode()).category();
        if (!Set.of("CUSTOMER_REQUEST", "DRIVER_OFFER", "ADVERTISEMENT", "SPAM", "OTHER").contains(internal)) internal = "";
        results.add(Map.of("category", category, "phrase", phrase, "status", status, "otherCategories", other, "internalCategory", internal));
      }
    }
    return Map.of("items", results);
  }

  @PostMapping("/rules/add")
  Object addRules(HttpServletRequest r, @RequestBody RuleAdditions body) {
    var actor = auth.require(r, "admin");
    if (body.rules == null || !RULE_CATEGORIES.containsAll(body.rules.keySet()))
      throw new ApiError(400, "Qoida toifasi noto‘g‘ri");
    var result = tx.execute(s -> {
      db.jdbc.queryForObject("select pg_advisory_xact_lock(91234565)", Object.class);
      var active = db.one("select id,rules::text as rules from rule_sets where active for update");
      var merged = (com.fasterxml.jackson.databind.node.ObjectNode) jsonRead((String) active.get("rules"));
      var categoriesByPhrase = new HashMap<String, Set<String>>();
      for (String category : RULE_CATEGORIES)
        for (var phrase : merged.path(category))
          categoriesByPhrase.computeIfAbsent(Classifier.normalize(phrase.asText()), k -> new HashSet<>()).add(category);
      int added = 0, duplicates = 0;
      for (String category : RULE_CATEGORIES) {
        var phrases = body.rules.get(category);
        if (phrases == null) continue;
        if (phrases.size() > 200) throw new ApiError(400, "Bir toifaga 200 tagacha yangi ibora kiriting");
        for (String raw : phrases) {
          if (raw != null && raw.isBlank()) continue;
          String phrase = bounded(raw, 200);
          String normalized = Classifier.normalize(phrase);
          if (normalized.isBlank()) throw new ApiError(400, "Ibora bo‘sh bo‘lmasligi kerak");
          var existing = categoriesByPhrase.get(normalized);
          if (existing != null) {
            if (!existing.contains(category)) throw new ApiError(409, "«" + phrase + "» boshqa toifada bor");
            duplicates++;
          } else {
            merged.withArray(category).add(phrase);
            categoriesByPhrase.put(normalized, Set.of(category));
            added++;
          }
        }
      }
      if (added == 0 && duplicates == 0) throw new ApiError(400, "Kamida bitta ibora kiriting");
      if (added > 0) {
        db.update("update rule_sets set active=false where id=?", active.get("id"));
        var row = db.one("insert into rule_sets(name,rules,active) values ('Iboralar yangilandi',?::jsonb,true) returning id", merged.toString());
        db.audit(actor.id(), "RULE_ADD", row.get("id"));
      }
      return Map.of("added", added, "duplicates", duplicates);
    });
    if (result.get("added") > 0) classifier.refresh();
    return result;
  }

  private JsonNode jsonRead(String value) {
    try { return json.readTree(value); }
    catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException("Filter configuration unavailable", e); }
  }

  @PostMapping("/rules")
  Object rules(HttpServletRequest r, @RequestBody Rules b) throws Exception {
    var a = auth.require(r, "super");
    if (b.rules == null
        || !b.rules
            .keySet()
            .equals(Set.of("customer", "driver", "cancel", "advertisement", "spam")))
      throw new ApiError(400, "Barcha qoida toifalari kerak");
    for (var values : b.rules.values()) {
      if (values.isEmpty() || values.size() > 200)
        throw new ApiError(400, "Iboralar soni noto‘g‘ri");
      for (String v : values) bounded(v, 200);
    }
    var row =
        db.one(
            "insert into rule_sets(name,rules) values (?,?::jsonb) returning id",
            bounded(b.name, 100),
            json.writeValueAsString(b.rules));
    db.audit(a.id(), "RULE_DRAFT", row.get("id"));
    return row;
  }

  public record RuleCase(String text, String expected) {}

  public record Validation(List<RuleCase> examples) {}

  @PostMapping("/rules/{id}/validate")
  Object validate(HttpServletRequest r, @PathVariable long id, @RequestBody Validation b)
      throws Exception {
    var a = auth.require(r, "super");
    if (b.examples == null || b.examples.size() < 12 || b.examples.size() > 500)
      throw new ApiError(400, "Kamida 12 ta ruxsatli sinov misoli kerak");
    JsonNode rules =
        json.readTree(
            (String)
                db.one("select rules::text as value from rule_sets where id=?", id).get("value"));
    int passed = 0;
    Set<String> covered = new HashSet<>();
    List<Map<String, Object>> failures = new ArrayList<>();
    int index = 0;
    for (var example : b.examples) {
      String text = bounded(example.text, 5000);
      String predicted = classifier.preview(text, rules).category();
      covered.add(example.expected);
      if (predicted.equals(example.expected)) passed++;
      else failures.add(Map.of("index", index, "expected", example.expected, "actual", predicted));
      index++;
    }
    boolean valid =
        passed == b.examples.size()
            && covered.containsAll(
                Set.of(
                    "CUSTOMER_REQUEST",
                    "DRIVER_OFFER",
                    "OTHER",
                    "UNCERTAIN",
                    "ADVERTISEMENT",
                    "SPAM"));
    db.update("update rule_sets set validated=? where id=? and not active", valid, id);
    db.audit(a.id(), "RULE_VALIDATE", id);
    return Map.of(
        "validated", valid, "passed", passed, "total", b.examples.size(), "failures", failures);
  }

  private boolean matches(JsonNode rules, String text, String type) {
    for (var v : rules.path(type)) if (text.contains(Classifier.normalize(v.asText()))) return true;
    return false;
  }

  @PostMapping("/rules/{id}/activate")
  void activate(HttpServletRequest r, @PathVariable long id) {
    var a = auth.require(r, "super");
    tx.executeWithoutResult(
        s -> {
          db.jdbc.queryForObject("select pg_advisory_xact_lock(91234565)", Object.class);
          var rule = db.one("select * from rule_sets where id=? for update", id);
          if (!(boolean) rule.get("validated"))
            throw new ApiError(422, "Avval qoidani sinov misollari bilan tekshiring");
          db.update("update rule_sets set active=false where active");
          db.update("update rule_sets set active=true where id=?", id);
          db.audit(a.id(), "RULE_ACTIVATE", id);
        });
    classifier.refresh();
  }

  @GetMapping("/userbot/status")
  Object userbot(HttpServletRequest r) {
    auth.require(r, "super");
    var g = gateway.getIfAvailable();
    return g == null ? Map.of("state", "NOT_CONFIGURED") : g.status();
  }

  @PostMapping("/userbot/reconnect")
  void reconnect(HttpServletRequest r) {
    var a = auth.require(r, "super");
    var g = gateway.getIfAvailable();
    if (g == null) throw new ApiError(503, "TDLight moduli sozlanmagan");
    g.reconnect();
    db.audit(a.id(), "USERBOT_RECONNECT", 1);
  }

  static String bounded(String value, int max) {
    if (value == null || value.isBlank() || value.length() > max)
      throw new ApiError(400, "Maydon bo‘sh yoki juda uzun");
    return value.strip();
  }
}
