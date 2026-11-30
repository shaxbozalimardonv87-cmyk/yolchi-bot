package uz.yolchi.poc;

import org.junit.jupiter.api.Test;
import uz.yolchi.poc.core.*;
import java.time.*;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static uz.yolchi.poc.core.DeliveryPolicy.State.*;

class CorePolicyTest {
    private final Instant t=Instant.parse("2026-01-01T00:00:00Z");
    @Test void sparseTelegramIdsDoNotDefineCheckpointContinuity(){
        var c=new ObservedCheckpoint();long a=c.observe(1024),b=c.observe(1048576),d=c.observe(9999999);
        c.confirm(d);assertThat(c.value()).isZero();c.confirm(a);assertThat(c.value()).isEqualTo(1);
        c.confirm(b);assertThat(c.value()).isEqualTo(3);c.confirm(d);assertThat(c.value()).isEqualTo(3);
    }
    @Test void cannotConfirmUnobservedEvent(){assertThatThrownBy(()->new ObservedCheckpoint().confirm(1)).isInstanceOf(IllegalArgumentException.class);}
    @Test void historyAndOffPeriodsAreNotImported(){
        var p=List.of(new MonitoringWindow.Period(t,t.plusSeconds(60)),new MonitoringWindow.Period(t.plusSeconds(120),null));
        assertThat(MonitoringWindow.accepts(p,t.minusSeconds(1))).isFalse();
        assertThat(MonitoringWindow.accepts(p,t)).isTrue();assertThat(MonitoringWindow.accepts(p,t.plusSeconds(60))).isFalse();
        assertThat(MonitoringWindow.accepts(p,t.plusSeconds(119))).isFalse();assertThat(MonitoringWindow.accepts(p,t.plusSeconds(120))).isTrue();
    }
    @Test void cancellationDoesNotEraseSentOrUncertainSends(){
        assertThat(DeliveryPolicy.cancel(PENDING)).isEqualTo(CANCELLED);
        assertThat(DeliveryPolicy.cancel(BLOCKED_PERMISSION)).isEqualTo(CANCELLED);
        assertThat(DeliveryPolicy.cancel(SENT)).isEqualTo(SENT);
        assertThat(DeliveryPolicy.cancel(SENDING)).isEqualTo(SENDING);
        assertThat(DeliveryPolicy.cancel(UNKNOWN)).isEqualTo(UNKNOWN);
    }
    @Test void ambiguousResponseNeverMeansSentOrBlindRetry(){
        assertThat(DeliveryPolicy.outcome(200,false)).isEqualTo(UNKNOWN);
        assertThat(DeliveryPolicy.outcome(503,false)).isEqualTo(UNKNOWN);
        assertThat(DeliveryPolicy.outcome(0,false)).isEqualTo(UNKNOWN);
        assertThat(DeliveryPolicy.outcome(429,false)).isEqualTo(RETRY_WAIT);
        assertThat(DeliveryPolicy.outcome(403,false)).isEqualTo(BLOCKED_PERMISSION);
    }
    @Test void retargetOnlyDefinitelyUnsent(){assertThat(DeliveryPolicy.canRetarget(PENDING)).isTrue();assertThat(DeliveryPolicy.canRetarget(UNKNOWN)).isFalse();assertThat(DeliveryPolicy.canRetarget(SENT)).isFalse();}
    @Test void splitPreservesTextAndEmoji(){
        String original="🚕 "+"o‘zgarmasin ".repeat(1000);
        var parts=DeliveryPolicy.split(original,4096);
        assertThat(String.join("",parts)).isEqualTo(original);
        assertThat(parts).allSatisfy(p->{assertThat(p.length()).isLessThanOrEqualTo(4096);assertThat(Character.isHighSurrogate(p.charAt(p.length()-1))).isFalse();});
    }
    @Test void groupLimitDoesNotBlockOtherGroup(){
        var l=new DeliveryPolicy.Limiter(2,10);
        assertThat(l.reserve(1,t)).isTrue();assertThat(l.reserve(1,t)).isTrue();assertThat(l.reserve(1,t)).isFalse();
        assertThat(l.reserve(2,t)).isTrue();assertThat(l.reserve(1,t.plusSeconds(60))).isTrue();
    }
    @Test void botWideLimitAppliesAcrossGroups(){var l=new DeliveryPolicy.Limiter(20,2);assertThat(l.reserve(1,t)).isTrue();assertThat(l.reserve(2,t)).isTrue();assertThat(l.reserve(3,t)).isFalse();assertThat(l.reserve(3,t.plusSeconds(1))).isTrue();}
    @Test void retryAfterCannotBeShortened(){var l=new DeliveryPolicy.Limiter(20,30);l.retryAfter(1,t,Duration.ofSeconds(30));l.retryAfter(1,t,Duration.ofSeconds(2));assertThat(l.reserve(1,t.plusSeconds(29))).isFalse();assertThat(l.reserve(2,t)).isTrue();assertThat(l.reserve(1,t.plusSeconds(30))).isTrue();}
    @Test void requestAndDriverFixtureRemainDifferent(){var r=new PocRules();assertThat(r.classify("mashina kerak",null).category()).isEqualTo(PocRules.Category.CUSTOMER_REQUEST);assertThat(r.classify("odam kerak",null).category()).isEqualTo(PocRules.Category.DRIVER_OFFER);}
    @Test void completedNeedNotPublished(){var r=new PocRules();assertThat(r.classify("mashina kerak emas",null).category()).isEqualTo(PocRules.Category.OTHER);assertThat(r.classify("mashina topdim",null).category()).isEqualTo(PocRules.Category.OTHER);}
    @Test void incompleteIntentStaysUncertain(){assertThat(new PocRules().classify("Ertaga boramizmi?",null).category()).isEqualTo(PocRules.Category.UNCERTAIN);}
}
