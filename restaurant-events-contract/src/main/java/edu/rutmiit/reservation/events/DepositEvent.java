package edu.rutmiit.reservation.events;

import java.time.LocalDateTime;


public sealed interface DepositEvent {

    /**
     * Депозит рассчитан по текущей загрузке ресторана и параметрам бронирования.
     */
    record Calculated(
            int guestsCount,
            LocalDateTime startTime,
            LocalDateTime endTime,
            String hallType,
            boolean nearWindow,
            int occupiedTables,
            int totalTables,
            double finalMultiplier,
            int depositAmount
    ) implements DepositEvent {}
}
