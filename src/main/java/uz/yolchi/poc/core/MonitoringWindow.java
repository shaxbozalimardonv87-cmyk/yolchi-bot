package uz.yolchi.poc.core;

import java.time.Instant;
import java.util.List;

public final class MonitoringWindow {
    private MonitoringWindow() {}
    public record Period(Instant start, Instant end) {
        public Period {
            if (start == null || (end != null && end.isBefore(start))) throw new IllegalArgumentException("Invalid period");
        }
        public boolean contains(Instant time) {
            return !time.isBefore(start) && (end == null || time.isBefore(end));
        }
    }
    public static boolean accepts(List<Period> periods, Instant originalSentAt) {
        return periods.stream().anyMatch(p -> p.contains(originalSentAt));
    }
}
