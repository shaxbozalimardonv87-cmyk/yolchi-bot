package uz.yolchi.poc.benchmark;

import uz.yolchi.poc.core.MessageEvent;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

public final class FixtureGenerator {
    private final UUID run;
    private final boolean allCustomers;
    public FixtureGenerator(UUID run,boolean allCustomers){this.run=run;this.allCustomers=allCustomers;}
    public MessageEvent event(long i,Instant now){
        int slot=(int)(i%10);
        long block=i/10;
        String request=(block%2==0?"Toshkentdan Samarqandga":"Samarqanddan Toshkentga")+" 2 kishi, mashina kerak";
        String text=allCustomers?request:switch(slot){
            case 0,1,2,3,4->"Toshkentdan Samarqandga odam olaman, joy bor";
            case 5->"Reklama xizmatlari";
            case 6->"Salom";
            case 7->"Ertaga boramizmi?";
            default->request;
        };
        long chat=-100000-i%100;
        long seq=i/100+1;
        long sender=allCustomers?i+1:block+1;
        return new MessageEvent(UUID.nameUUIDFromBytes((run+":"+i).getBytes(StandardCharsets.UTF_8)),run,
            chat,seq,seq*1024+17,0,sender,now,now,text);
    }
}
