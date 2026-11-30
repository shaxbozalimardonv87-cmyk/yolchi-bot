package uz.yolchi.poc.benchmark;

/** Pacing is independent of producer success; reports expose missed throughput. */
public record LoadShape(int rate,int seconds,boolean burst) {
    public long totalEvents(){return burst?30L*200+60L*300+30L*200:(long)rate*seconds;}
    public int totalSeconds(){return burst?120:seconds;}
    public long dueNanos(long index){
        if(index<0||index>=totalEvents())throw new IllegalArgumentException("Outside load schedule");
        if(!burst)return index*1_000_000_000L/rate;
        if(index<6000)return index*1_000_000_000L/200;
        if(index<24000)return 30_000_000_000L+(index-6000)*1_000_000_000L/300;
        return 90_000_000_000L+(index-24000)*1_000_000_000L/200;
    }
}
