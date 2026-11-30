package uz.yolchi.poc.core;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Real Telegram identifiers must be mapped explicitly; synthetic sequence is not message ID. */
public record MessageEvent(UUID id, UUID runId, long chatId, long observedSeq, long messageId,
                           int revision, Long senderId, Instant sentAt, Instant receivedAt, String text) {
    public MessageEvent {
        Objects.requireNonNull(id); Objects.requireNonNull(runId);
        Objects.requireNonNull(sentAt); Objects.requireNonNull(receivedAt); Objects.requireNonNull(text);
        if (observedSeq < 1 || revision < 0) throw new IllegalArgumentException("Invalid event sequence/revision");
    }
}
