package uz.yolchi.poc.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** Small executable reference model. Persistent SQL ledger is used in the harness. */
public final class ObservedCheckpoint {
    private final Map<Long, Boolean> pending = new LinkedHashMap<>();
    private long next;
    private long checkpoint;
    public synchronized long observe(long ignoredTelegramMessageId) {
        pending.put(++next, false);
        return next;
    }
    public synchronized void confirm(long sequence) {
        if (sequence <= checkpoint) return;
        if (!pending.containsKey(sequence)) throw new IllegalArgumentException("Unobserved sequence");
        pending.put(sequence, true);
        while (Boolean.TRUE.equals(pending.get(checkpoint + 1))) pending.remove(++checkpoint);
    }
    public synchronized long value() { return checkpoint; }
}
