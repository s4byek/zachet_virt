package edu.rutmiit.reservation.events;

import java.time.Instant;
import java.util.UUID;


public record EventMetadata(
        String eventId,
        Instant timestamp,
        String source,
        String eventType,
        Integer eventVersion,
        String requestId,
        String traceparent
) {
    public EventMetadata {
        if (eventVersion == null) eventVersion = 1;
    }

    public EventMetadata(String eventId, Instant timestamp, String source, String eventType) {
        this(eventId, timestamp, source, eventType, 1, null, null);
    }

    public static EventMetadata create(String source, String eventType) {
        return create(source, eventType, null, null);
    }

    public static EventMetadata create(String source, String eventType, String requestId, String traceparent) {
        return new EventMetadata(UUID.randomUUID().toString(), Instant.now(), source, eventType, 1, requestId, traceparent);
    }
}
