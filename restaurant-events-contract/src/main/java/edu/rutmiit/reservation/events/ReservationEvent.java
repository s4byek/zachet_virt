package edu.rutmiit.reservation.events;

import java.time.LocalDateTime;


public sealed interface ReservationEvent {

    /**
     * Бронь создана, депозит уже рассчитан, но пользователь еще не нажал "оплатить".
     */
    record Created(
            Long reservationId,
            Long tableId,
            String tableNumber,
            String guestName,
            String phone,
            String email,
            int guestsCount,
            LocalDateTime startTime,
            LocalDateTime endTime,
            int depositAmount,
            String hallType,
            boolean nearWindow,
            double occupancyPercent
    ) implements ReservationEvent {}

    
    record Enriched(
            Long reservationId,
            String loadLevel,
            String depositCategory,
            String durationCategory,
            double priorityScore,
            String recommendation
    ) implements ReservationEvent {}

    /**
     * Бронь оплачена. В учебном проекте оплаты настоящей нет - это имитация кнопкой.
     */
    record Paid(
            Long reservationId,
            int depositAmount
    ) implements ReservationEvent {}

    /**
     * Бронь отменена. По нашей бизнес-модели отменить можно всегда.
     */
    record Cancelled(
            Long reservationId,
            String guestName,
            LocalDateTime startTime
    ) implements ReservationEvent {}
}
