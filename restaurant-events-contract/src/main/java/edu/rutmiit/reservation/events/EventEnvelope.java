package edu.rutmiit.reservation.events;


public record EventEnvelope<T>(
        EventMetadata metadata,
        T payload
) {
    /**
     * Упаковывает payload в envelope с автоматически заполненными метаданными.
     */
    public static <T> EventEnvelope<T> wrap(T payload, String source, String eventType) {
        return new EventEnvelope<>(
                EventMetadata.create(source, eventType),
                payload
        );
    }
}
