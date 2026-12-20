package edu.rutmiit.reservation.service.event;

import edu.rutmiit.reservation.apicontract.dto.DepositBreakdownResponse;
import edu.rutmiit.reservation.apicontract.dto.DepositCalculationRequest;
import edu.rutmiit.reservation.events.DepositEvent;
import edu.rutmiit.reservation.events.EventEnvelope;
import edu.rutmiit.reservation.events.RoutingKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;


@Component
public class DepositEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(DepositEventPublisher.class);
    private static final String SOURCE = "reservation-service";

    private final RabbitTemplate rabbitTemplate;

    public DepositEventPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public void publishCalculated(DepositCalculationRequest request, DepositBreakdownResponse breakdown) {
        var event = new DepositEvent.Calculated(
                request.guestsCount(),
                request.startTime(),
                request.endTime(),
                request.hallType() != null ? request.hallType().name() : "MAIN",
                Boolean.TRUE.equals(request.nearWindow()),
                breakdown.getOccupiedTables(),
                breakdown.getTotalTables(),
                breakdown.getFinalMultiplier(),
                breakdown.getRoundedAmount()
        );
        send(RoutingKeys.DEPOSIT_CALCULATED, event);
    }

    private void send(String routingKey, DepositEvent event) {
        try {
            EventEnvelope<DepositEvent> envelope = EventEnvelope.wrap(event, SOURCE, routingKey);
            rabbitTemplate.convertAndSend(RoutingKeys.EXCHANGE, routingKey, envelope);
            log.info("Deposit event sent: {} [eventId={}]", routingKey, envelope.metadata().eventId());
        } catch (Exception e) {
            log.error("Failed to send deposit event {}: {}", routingKey, e.getMessage());
        }
    }
}
