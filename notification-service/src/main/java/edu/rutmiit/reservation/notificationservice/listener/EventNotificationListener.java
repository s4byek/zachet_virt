package edu.rutmiit.reservation.notificationservice.listener;

import edu.rutmiit.reservation.events.DepositEvent;
import edu.rutmiit.reservation.events.EventMetadata;
import edu.rutmiit.reservation.events.ReservationEvent;
import edu.rutmiit.reservation.notificationservice.config.RabbitMQConfig;
import edu.rutmiit.reservation.notificationservice.websocket.NotificationWebSocketHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class EventNotificationListener {

    private static final Logger log = LoggerFactory.getLogger(EventNotificationListener.class);

    private final NotificationWebSocketHandler webSocketHandler;
    private final JsonMapper jsonMapper;
    private final Set<String> processedEventIds = ConcurrentHashMap.newKeySet();

    public EventNotificationListener(NotificationWebSocketHandler webSocketHandler,
                                     JsonMapper jsonMapper) {
        this.webSocketHandler = webSocketHandler;
        this.jsonMapper = jsonMapper;
    }

    @RabbitListener(queues = RabbitMQConfig.NOTIFICATIONS_QUEUE, messageConverter = "")
    public void handleEvent(Message message) {
        try {
            JsonNode root = jsonMapper.readTree(message.getBody());
            EventMetadata metadata = jsonMapper.treeToValue(root.get("metadata"), EventMetadata.class);

            if (!processedEventIds.add(metadata.eventId())) {
                log.warn("Duplicate notification skipped: eventId={}", metadata.eventId());
                return;
            }

            String eventType = metadata.eventType();
            String title = buildTitle(eventType);
            String description = buildDescription(eventType, root.get("payload"));
            String icon = resolveIcon(eventType);
            String level = resolveLevel(eventType);

            String notificationJson = jsonMapper.writeValueAsString(
                    new NotificationPayload(
                            "NOTIFICATION",
                            metadata.eventId(),
                            eventType,
                            title,
                            description,
                            icon,
                            level,
                            metadata.source(),
                            metadata.timestamp().toString(),
                            Instant.now().toString()
                    )
            );

            webSocketHandler.broadcast(notificationJson);
            log.info("[NOTIFY] {} | {} (clients: {})",
                    eventType, description, webSocketHandler.getActiveConnectionCount());
        } catch (Exception e) {
            log.error("Failed to process notification event: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to process notification event", e);
        }
    }

    private String buildTitle(String eventType) {
        return switch (eventType) {
            case "reservation.created" -> "Новое бронирование";
            case "reservation.paid" -> "Бронь оплачена";
            case "reservation.cancelled" -> "Бронь отменена";
            case "reservation.enriched" -> "Аналитика брони";
            case "deposit.calculated" -> "Депозит рассчитан";
            default -> "Событие: " + eventType;
        };
    }

    private String buildDescription(String eventType, JsonNode payload) {
        try {
            return switch (eventType) {
                case "reservation.created" -> {
                    ReservationEvent.Created e = jsonMapper.treeToValue(payload, ReservationEvent.Created.class);
                    yield "Создана бронь #%d для %s, стол %s, гостей=%d, депозит=%d".formatted(
                            e.reservationId(), e.guestName(), e.tableNumber(), e.guestsCount(), e.depositAmount());
                }
                case "reservation.paid" -> {
                    ReservationEvent.Paid e = jsonMapper.treeToValue(payload, ReservationEvent.Paid.class);
                    yield "Оплачена бронь #%d, сумма депозита: %d".formatted(e.reservationId(), e.depositAmount());
                }
                case "reservation.cancelled" -> {
                    ReservationEvent.Cancelled e = jsonMapper.treeToValue(payload, ReservationEvent.Cancelled.class);
                    yield "Отменена бронь #%d для %s (время: %s)".formatted(
                            e.reservationId(), e.guestName(), e.startTime());
                }
                case "reservation.enriched" -> {
                    ReservationEvent.Enriched e = jsonMapper.treeToValue(payload, ReservationEvent.Enriched.class);
                    yield "Бронь #%d: load=%s, deposit=%s, duration=%s, priority=%.1f".formatted(
                            e.reservationId(), e.loadLevel(), e.depositCategory(),
                            e.durationCategory(), e.priorityScore());
                }
                case "deposit.calculated" -> {
                    DepositEvent.Calculated e = jsonMapper.treeToValue(payload, DepositEvent.Calculated.class);
                    yield "Депозит: %d гостей, %s, занято %d/%d, итог=%d".formatted(
                            e.guestsCount(), e.hallType(), e.occupiedTables(), e.totalTables(), e.depositAmount());
                }
                default -> "Unknown event: " + eventType;
            };
        } catch (Exception e) {
            return "Событие " + eventType + " (ошибка парсинга)";
        }
    }

    private String resolveIcon(String eventType) {
        return switch (eventType) {
            case "reservation.created" -> "user-plus";
            case "reservation.paid" -> "book-edit";
            case "reservation.cancelled" -> "user-remove";
            case "reservation.enriched" -> "analytics";
            case "deposit.calculated" -> "book-plus";
            default -> "bell";
        };
    }

    private String resolveLevel(String eventType) {
        return switch (eventType) {
            case "reservation.cancelled" -> "warning";
            case "reservation.enriched", "deposit.calculated" -> "info";
            default -> "success";
        };
    }

    record NotificationPayload(
            String type,
            String eventId,
            String eventType,
            String title,
            String description,
            String icon,
            String level,
            String source,
            String eventTimestamp,
            String receivedAt
    ) {
    }
}
