package edu.rutmiit.reservation.service.event;

import edu.rutmiit.reservation.apicontract.dto.ReservationResponse;
import edu.rutmiit.reservation.events.EventEnvelope;
import edu.rutmiit.reservation.events.EventMetadata;
import edu.rutmiit.reservation.events.ReservationEvent;
import edu.rutmiit.reservation.events.RoutingKeys;
import io.micrometer.tracing.Tracer;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Component
@Transactional(propagation = Propagation.MANDATORY)
public class ReservationEventPublisher {

    private static final String SOURCE = "reservation-service";

    private final OutboxStore outbox;
    private final Tracer tracer;

    public ReservationEventPublisher(OutboxStore outbox, Tracer tracer) {
        this.outbox = outbox;
        this.tracer = tracer;
    }

    public void publishCreated(ReservationResponse reservation) {
        var event = new ReservationEvent.Created(
                reservation.getId(),
                reservation.getTable().getId(),
                reservation.getTable().getNumber(),
                reservation.getGuestName(),
                reservation.getPhone(),
                reservation.getEmail(),
                reservation.getGuestsCount(),
                reservation.getStartTime(),
                reservation.getEndTime(),
                reservation.getDepositAmount(),
                reservation.getTable().getHallType().name(),
                Boolean.TRUE.equals(reservation.getTable().getNearWindow()),
                reservation.getDepositBreakdown() != null
                        ? reservation.getDepositBreakdown().getOccupancyPercent()
                        : 0.0
        );
        append(reservation.getId(), RoutingKeys.RESERVATION_CREATED, event);
    }

    public void publishPaid(ReservationResponse reservation) {
        var event = new ReservationEvent.Paid(
                reservation.getId(),
                reservation.getDepositAmount()
        );
        append(reservation.getId(), RoutingKeys.RESERVATION_PAID, event);
    }

    public void publishCancelled(ReservationResponse reservation) {
        var event = new ReservationEvent.Cancelled(
                reservation.getId(),
                reservation.getGuestName(),
                reservation.getStartTime()
        );
        append(reservation.getId(), RoutingKeys.RESERVATION_CANCELLED, event);
    }

    private void append(long reservationId, String routingKey, ReservationEvent event) {
        String requestId = MDC.get("requestId");
        if (requestId == null) requestId = UUID.randomUUID().toString();
        String sourceTrace = null;
        var span = tracer.currentSpan();
        if (span != null) {
            var context = span.context();
            sourceTrace = "00-" + context.traceId() + "-" + context.spanId()
                    + (Boolean.TRUE.equals(context.sampled()) ? "-01" : "-00");
        }
        outbox.append(reservationId, new EventEnvelope<>(EventMetadata.create(SOURCE, routingKey, requestId, sourceTrace), event));
    }
}
