package uz.yolchi.poc.core;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/** Deterministic policy probe. Real Bot API sender is intentionally not connected in local PoC. */
public final class DeliveryPolicy {
    public enum State { PENDING, SENDING, SENT, RETRY_WAIT, BLOCKED_PERMISSION, CANCELLED, UNKNOWN, FAILED }
    public static State outcome(int httpStatus, boolean validSuccessBody) {
        if (httpStatus == 200 && validSuccessBody) return State.SENT;
        if (httpStatus == 429) return State.RETRY_WAIT;
        if (httpStatus == 403) return State.BLOCKED_PERMISSION;
        if (httpStatus >= 500 || httpStatus <= 0 || httpStatus == 200) return State.UNKNOWN;
        return State.FAILED;
    }
    public static State cancel(State state) {
        return switch (state) {
            case PENDING, RETRY_WAIT, BLOCKED_PERMISSION -> State.CANCELLED;
            default -> state; // In-flight/UNKNOWN cannot be asserted to be unsent.
        };
    }
    public static boolean canRetarget(State state) {
        return state == State.PENDING || state == State.RETRY_WAIT || state == State.BLOCKED_PERMISSION;
    }
    public static List<String> split(String text, int maxUtf16Units) {
        if (maxUtf16Units < 2) throw new IllegalArgumentException("Part size too small");
        List<String> parts = new ArrayList<>();
        for (int at = 0; at < text.length();) {
            int end = Math.min(at + maxUtf16Units, text.length());
            if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) end--;
            parts.add(text.substring(at, end)); at = end;
        }
        return parts;
    }
    public static final class Limiter {
        private final int perGroup, global;
        private final Map<Long, Deque<Instant>> groups = new HashMap<>();
        private final Deque<Instant> all = new ArrayDeque<>();
        private final Map<Long, Instant> blockedUntil = new HashMap<>();
        public Limiter(int perGroupPerMinute, int globalPerSecond) {
            if (perGroupPerMinute < 1 || globalPerSecond < 1) throw new IllegalArgumentException();
            perGroup = perGroupPerMinute; global = globalPerSecond;
        }
        public synchronized void retryAfter(long chat, Instant now, Duration wait) {
            if (wait.isNegative()) throw new IllegalArgumentException();
            blockedUntil.merge(chat, now.plus(wait), (a,b) -> a.isAfter(b) ? a : b);
        }
        public synchronized boolean reserve(long chat, Instant now) {
            if (blockedUntil.getOrDefault(chat, Instant.MIN).isAfter(now)) return false;
            var q = groups.computeIfAbsent(chat, unused -> new ArrayDeque<>());
            prune(q, now.minusSeconds(60)); prune(all, now.minusSeconds(1));
            if (q.size() >= perGroup || all.size() >= global) return false;
            q.addLast(now); all.addLast(now); return true;
        }
        private static void prune(Deque<Instant> q, Instant threshold) {
            while (!q.isEmpty() && !q.peekFirst().isAfter(threshold)) q.removeFirst();
        }
    }
}
