package uz.yolchi.poc;
import org.junit.jupiter.api.Test;
import uz.yolchi.poc.benchmark.LoadShape;
import static org.assertj.core.api.Assertions.*;
class LoadShapeTest {
    @Test void requiredSteadyRunHas360000Events(){var s=new LoadShape(200,1800,false);assertThat(s.totalEvents()).isEqualTo(360000);assertThat(s.dueNanos(359999)).isEqualTo(1799995000000L);}
    @Test void requiredBurstRunHas18000Events(){assertThat(new LoadShape(300,60,false).totalEvents()).isEqualTo(18000);}
    @Test void transitionPreservesContinuousPacing(){var s=new LoadShape(200,30,true);assertThat(s.totalEvents()).isEqualTo(30000);assertThat(s.dueNanos(6000)).isEqualTo(30_000_000_000L);assertThat(s.dueNanos(24000)).isEqualTo(90_000_000_000L);assertThat(s.totalSeconds()).isEqualTo(120);}
}
