package edu.rutmiit.reservation.service.event;

import edu.rutmiit.reservation.events.EventEnvelope;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Repository
public class OutboxStore {
    record PendingEvent(UUID id, String routingKey, String payload, String requestId, int attemptCount) {}
    record Backlog(long count, Instant oldest) {}

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    public OutboxStore(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    void append(long reservationId, EventEnvelope<?> event) {
        var metadata = event.metadata();
        jdbc.update("""
                INSERT INTO outbox_events (event_id, reservation_id, routing_key, payload, request_id, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, UUID.fromString(metadata.eventId()), reservationId, metadata.eventType(),
                json.writeValueAsString(event), metadata.requestId(), OffsetDateTime.ofInstant(metadata.timestamp(), ZoneOffset.UTC));
    }

    PendingEvent claim() {
        // Резервируем отправку одним SQL. Пока ждём RabbitMQ, строка и соединение с БД свободны.
        return jdbc.query("""
                WITH ready AS (
                    SELECT event_id FROM outbox_events
                    WHERE published_at IS NULL AND next_attempt_at <= clock_timestamp()
                    ORDER BY next_attempt_at, occurred_at, event_id
                    LIMIT 1 FOR UPDATE SKIP LOCKED
                )
                UPDATE outbox_events e
                SET attempt_count = attempt_count + 1, next_attempt_at = clock_timestamp() + INTERVAL '10 seconds'
                FROM ready WHERE e.event_id = ready.event_id
                RETURNING e.event_id, e.routing_key, e.payload, e.request_id, e.attempt_count
                """, rows -> rows.next() ? new PendingEvent(rows.getObject("event_id", UUID.class),
                rows.getString("routing_key"), rows.getString("payload"), rows.getString("request_id"),
                rows.getInt("attempt_count")) : null);
    }

    boolean markPublished(PendingEvent event) {
        return jdbc.update("""
                UPDATE outbox_events SET published_at = clock_timestamp()
                WHERE event_id = ? AND attempt_count = ? AND published_at IS NULL
                """, event.id(), event.attemptCount()) == 1;
    }

    void retryLater(PendingEvent event, long delaySeconds) {
        jdbc.update("""
                UPDATE outbox_events SET next_attempt_at = clock_timestamp() + INTERVAL '1 second' * ?
                WHERE event_id = ? AND attempt_count = ? AND published_at IS NULL
                """, delaySeconds, event.id(), event.attemptCount());
    }

    Backlog backlog() {
        return jdbc.queryForObject("""
                SELECT count(*) AS pending, min(occurred_at) AS oldest FROM outbox_events WHERE published_at IS NULL
                """, (row, index) -> {
            var oldest = row.getObject("oldest", OffsetDateTime.class);
            return new Backlog(row.getLong("pending"), oldest == null ? null : oldest.toInstant());
        });
    }
}
