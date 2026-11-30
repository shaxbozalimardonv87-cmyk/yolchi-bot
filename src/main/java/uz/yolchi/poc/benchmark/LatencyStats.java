package uz.yolchi.poc.benchmark;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.LongAdder;

public final class LatencyStats {
    private final AtomicLongArray buckets=new AtomicLongArray(60002);
    private final LongAdder count=new LongAdder();
    public void record(long millis){buckets.incrementAndGet((int)Math.min(60001,Math.max(0,millis)));count.increment();}
    public Map<String,Object> snapshot(){
        Map<String,Object> m=new LinkedHashMap<>();m.put("count",count.sum());
        for(double p:new double[]{.50,.95,.99}){
            long target=(long)Math.ceil(count.sum()*p),sum=0;int b=0;
            while(b<buckets.length()-1 && (sum+=buckets.get(b))<target)b++;
            m.put("p"+(int)(p*100)+"Millis",b);
        }
        m.put("overflowOver60Seconds",buckets.get(60001));return m;
    }
}
