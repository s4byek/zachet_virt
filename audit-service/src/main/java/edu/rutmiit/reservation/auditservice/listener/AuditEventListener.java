package edu.rutmiit.reservation.auditservice.listener;

import edu.rutmiit.reservation.auditservice.config.RabbitMQConfig;
import edu.rutmiit.reservation.auditservice.model.AuditEntry;
import edu.rutmiit.reservation.auditservice.storage.AuditStorage;
import edu.rutmiit.reservation.events.DepositEvent;
import edu.rutmiit.reservation.events.EventMetadata;
import edu.rutmiit.reservation.events.ReservationEvent;
import edu.rutmiit.reservation.events.RoutingKeys;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;


@Component
public class AuditEventListener {

    private static final Logger log = LoggerFactory.getLogger(AuditEventListener.class);

    private final AuditStorage auditStorage;
    private final JsonMapper jsonMapper;
    private final Counter attempts;
    private final Counter processed;
    private final Counter duplicates;

    public AuditEventListener(AuditStorage auditStorage, JsonMapper jsonMapper, MeterRegistry meters) {
        this.auditStorage = auditStorage;
        this.jsonMapper = jsonMapper.rebuild().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        attempts = meters.counter("restaurant.audit.delivery.attempts");
        processed = meters.counter("restaurant.audit.events", "result", "processed");
        duplicates = meters.counter("restaurant.audit.events", "result", "duplicate");
    }

    @RabbitListener(queues = RabbitMQConfig.AUDIT_QUEUE, messageConverter = "")
    public void handleEvent(Message message) {
        attempts.increment();
        JsonNode root = jsonMapper.readTree(message.getBody());
        if (root == null || !root.path("metadata").isObject() || !root.path("payload").isObject()) {
            throw new IllegalArgumentException("Событие должно содержать metadata и payload");
        }
        EventMetadata metadata = jsonMapper.treeToValue(root.get("metadata"), EventMetadata.class);
        validate(metadata);

        String description = buildDescription(metadata.eventType(), root.get("payload"));
        AuditEntry entry = auditStorage.save(new AuditEntry(0, metadata.eventId(), metadata.eventType(),
                metadata.source(), metadata.timestamp(), Instant.now(), description));

        // save возвращается после commit. Контейнер подтверждает сообщение после выхода из слушателя.
        if (entry == null) {
            duplicates.increment();
            log.atInfo().addKeyValue("event", "audit.duplicate").addKeyValue("eventId", metadata.eventId())
                    .log("Повторная доставка события");
            return;
        }
        processed.increment();
        log.atInfo().addKeyValue("event", "audit.processed").addKeyValue("eventId", metadata.eventId())
                .addKeyValue("eventType", metadata.eventType()).addKeyValue("sequence", entry.sequenceNumber())
                .addKeyValue("sourceTraceparent", metadata.traceparent()).log("Событие записано в аудит");
    }

    private static void validate(EventMetadata metadata) {
        if (metadata.eventId() == null || metadata.eventId().length() != 36
                || metadata.eventType() == null || metadata.eventType().isBlank()
                || metadata.source() == null || metadata.source().isBlank()
                || metadata.timestamp() == null || metadata.eventVersion() != 1) {
            throw new IllegalArgumentException("Отсутствуют обязательные метаданные или версия события не поддерживается");
        }
        UUID.fromString(metadata.eventId());
    }

    private String buildDescription(String eventType, JsonNode payloadNode) {
        return switch (eventType) {
            case RoutingKeys.RESERVATION_CREATED -> {
                ReservationEvent.Created e = jsonMapper.treeToValue(payloadNode, ReservationEvent.Created.class);
                if (!payloadNode.path("reservationId").isIntegralNumber() || e.reservationId() <= 0
                        || !payloadNode.path("tableNumber").isTextual() || e.tableNumber().isBlank()
                        || !payloadNode.path("guestName").isTextual() || e.guestName().isBlank()
                        || !payloadNode.path("guestsCount").isIntegralNumber() || e.guestsCount() < 1
                        || !payloadNode.path("depositAmount").isIntegralNumber() || e.depositAmount() < 0) {
                    throw new IllegalArgumentException("Некорректные данные reservation.created");
                }
                yield String.format("Reservation #%d created for %s, table %s, guests=%d, deposit=%d",
                        e.reservationId(), e.guestName(), e.tableNumber(), e.guestsCount(), e.depositAmount());
            }
            case RoutingKeys.RESERVATION_PAID -> {
                ReservationEvent.Paid e = jsonMapper.treeToValue(payloadNode, ReservationEvent.Paid.class);
                yield String.format("Reservation #%d paid, deposit=%d", e.reservationId(), e.depositAmount());
            }
            case RoutingKeys.RESERVATION_ENRICHED -> {
                ReservationEvent.Enriched e = jsonMapper.treeToValue(payloadNode, ReservationEvent.Enriched.class);
                yield String.format("Reservation #%d enriched: load=%s, deposit=%s, duration=%s, priority=%.1f, recommendation=%s",
                        e.reservationId(), e.loadLevel(), e.depositCategory(), e.durationCategory(),
                        e.priorityScore(), e.recommendation());
            }
            case RoutingKeys.RESERVATION_CANCELLED -> {
                ReservationEvent.Cancelled e = jsonMapper.treeToValue(payloadNode, ReservationEvent.Cancelled.class);
                yield String.format("Reservation #%d cancelled for %s at %s",
                        e.reservationId(), e.guestName(), e.startTime());
            }
            case RoutingKeys.DEPOSIT_CALCULATED -> {
                DepositEvent.Calculated e = jsonMapper.treeToValue(payloadNode, DepositEvent.Calculated.class);
                yield String.format("Deposit calculated: guests=%d, hall=%s, occupied=%d/%d, multiplier=%.2f, amount=%d",
                        e.guestsCount(), e.hallType(), e.occupiedTables(), e.totalTables(),
                        e.finalMultiplier(), e.depositAmount());
            }
            default -> "Unknown event: " + eventType;
        };
    }
}
