package edu.rutmiit.reservation.grpcenrichment.publisher;

import edu.rutmiit.reservation.events.EventEnvelope;
import edu.rutmiit.reservation.events.ReservationEvent;
import edu.rutmiit.reservation.events.RoutingKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/**
 * Публикация события reservation.enriched в RabbitMQ.
 *
 * Это аналог ReservationEventPublisher в reservation-service, но тут публикуется
 * результат работы gRPC-аналитики, а не основное бизнес-событие бронирования.
 */
@Component
public class EnrichmentEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(EnrichmentEventPublisher.class);
    private static final String SOURCE = "grpc-reservation-enrichment-client";

    private final RabbitTemplate rabbitTemplate;

    public EnrichmentEventPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    /**
     * Отправляет reservation.enriched. Если RabbitMQ временно недоступен,
     * ошибка пишется в лог, чтобы сам listener не скрывал проблему молча.
     */
    public void publishEnriched(ReservationEvent.Enriched enrichedEvent) {
        try {
            EventEnvelope<ReservationEvent> envelope = EventEnvelope.wrap(
                    enrichedEvent, SOURCE, RoutingKeys.RESERVATION_ENRICHED);

            rabbitTemplate.convertAndSend(
                    RoutingKeys.EXCHANGE,
                    RoutingKeys.RESERVATION_ENRICHED,
                    envelope);

            log.info("Event sent: {} [reservationId={}, eventId={}]",
                    RoutingKeys.RESERVATION_ENRICHED,
                    enrichedEvent.reservationId(),
                    envelope.metadata().eventId());

        } catch (Exception e) {
            log.error("Failed to send event {}: {}",
                    RoutingKeys.RESERVATION_ENRICHED, e.getMessage());
        }
    }
}
