package uz.yolchi.poc.telegram;

import it.tdlight.Init;
import it.tdlight.Log;
import it.tdlight.Slf4JLogMessageHandler;
import it.tdlight.client.*;
import it.tdlight.jni.TdApi;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;

/** Opt-in, read-only test observer. No history calls, raw text logging, or Telegram sends. */
public final class TdLightProbe {
    private TdLightProbe() {}
    public static void main(String[] args) throws Exception {
        Init.init();
        Log.setLogMessageHandler(0,new Slf4JLogMessageHandler());
        if(args.length==1 && args[0].equals("--native-check")){
            System.out.println("TDLIGHT_NATIVE_OK java="+System.getProperty("java.version")+" arch="+System.getProperty("os.arch"));return;
        }
        if(!"true".equals(System.getenv("POC_REAL_TELEGRAM")))
            throw new IllegalStateException("Live observer disabled. Native check needs no credentials.");
        int apiId=Integer.parseInt(required("TELEGRAM_API_ID"));
        String apiHash=required("TELEGRAM_API_HASH");
        Set<Long> allowed=new HashSet<>();for(String id:required("POC_SOURCE_CHAT_IDS").split(","))allowed.add(Long.parseLong(id.trim()));
        if(allowed.isEmpty())throw new IllegalArgumentException("Explicit test chat allowlist required");
        Instant start=Instant.parse(required("POC_MONITORING_STARTED_AT"));
        int duration=Integer.parseInt(System.getenv().getOrDefault("POC_OBSERVE_SECONDS","60"));
        if(duration<1||duration>86400)throw new IllegalArgumentException("Invalid observer duration");
        Path session=Path.of(System.getenv().getOrDefault("POC_SESSION_DIR",".local/tdlight-session"));
        Files.createDirectories(session);Files.setPosixFilePermissions(session,PosixFilePermissions.fromString("rwx------"));
        var settings=TDLibSettings.create(new APIToken(apiId,apiHash));
        settings.setDatabaseDirectoryPath(session.resolve("data"));
        settings.setDownloadedFilesDirectoryPath(session.resolve("downloads"));
        settings.setFileDatabaseEnabled(false);settings.setChatInfoDatabaseEnabled(false);settings.setMessageDatabaseEnabled(false);
        Map<String,LongAdder> counts=new ConcurrentHashMap<>();
        Set<String> observed=ConcurrentHashMap.newKeySet();
        try(var factory=new SimpleTelegramClientFactory()){
            var builder=factory.builder(settings);
            builder.addUpdateHandler(TdApi.UpdateNewMessage.class,u->{
                var m=u.message;if(!allowed.contains(m.chatId)||m.date<start.getEpochSecond())return;
                if(observed.size()>=50000){increment(counts,"observerCapacityReached");return;}
                if(!observed.add(m.chatId+":"+m.id)){increment(counts,"replayedNewMessage");return;}
                increment(counts,m.content instanceof TdApi.MessageText?"newText":"excludedMedia");
                if(m.forwardInfo!=null)increment(counts,"forwarded");
                if(m.senderId instanceof TdApi.MessageSenderUser)increment(counts,"identifiedPostingUser");
                else increment(counts,"nonUserSender");
            });
            builder.addUpdateHandler(TdApi.UpdateMessageContent.class,u->{
                if(allowed.contains(u.chatId)&&observed.contains(u.chatId+":"+u.messageId))increment(counts,"contentUpdate");
            });
            builder.addUpdateHandler(TdApi.UpdateDeleteMessages.class,u->{
                if(!allowed.contains(u.chatId))return;
                for(long id:u.messageIds)if(observed.contains(u.chatId+":"+id))increment(counts,"deleteUpdate");
            });
            builder.addUpdateHandler(TdApi.UpdateConnectionState.class,u->increment(counts,"connectionStateChange"));
            try(var client=builder.build(AuthenticationSupplier.consoleLogin())){
                client.getMeAsync().get(3,TimeUnit.MINUTES);
                System.out.println("Read-only test observer ready; raw messages are not printed.");
                for(int elapsed=0;elapsed<duration;elapsed++){
                    Thread.sleep(1000);
                    if((elapsed+1)%10==0){Map<String,Long> snapshot=new TreeMap<>();counts.forEach((key,value)->snapshot.put(key,value.sum()));System.out.println("OBSERVER_COUNTS "+snapshot);}
                }
            }
        }
    }
    private static void increment(Map<String,LongAdder> counters,String key){counters.computeIfAbsent(key,k->new LongAdder()).increment();}
    private static String required(String key){String value=System.getenv(key);if(value==null||value.isBlank())throw new IllegalArgumentException("Missing local setting: "+key);return value;}
}
