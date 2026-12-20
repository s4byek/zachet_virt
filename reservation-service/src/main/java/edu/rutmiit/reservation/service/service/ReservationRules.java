package edu.rutmiit.reservation.service.service;

import edu.rutmiit.reservation.apicontract.exception.ReservationRuleViolationException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;

@Component
public class ReservationRules {
    public void validateInterval(LocalDateTime startTime, LocalDateTime endTime) {
        if (startTime == null || endTime == null) {
            throw new ReservationRuleViolationException("Укажите начало и окончание бронирования");
        }
        if (!endTime.isAfter(startTime)) {
            throw new ReservationRuleViolationException("Окончание брони должно быть позже начала");
        }
        if (!startTime.toLocalDate().equals(endTime.toLocalDate())) {
            throw new ReservationRuleViolationException("Бронь должна быть в пределах одного календарного дня");
        }
        if (Duration.between(startTime, endTime).toMinutes() < 30) {
            throw new ReservationRuleViolationException("Минимальная длительность брони — 30 минут");
        }
        if (!isHalfHourAligned(startTime) || !isHalfHourAligned(endTime)) {
            throw new ReservationRuleViolationException("Время бронирования указывается с шагом 30 минут");
        }
    }

    public void validateGuestsCount(int guestsCount) {
        if (guestsCount < 1 || guestsCount > 30) {
            throw new ReservationRuleViolationException("Количество гостей должно быть от 1 до 30");
        }
    }

    private boolean isHalfHourAligned(LocalDateTime time) {
        return time.getSecond() == 0 && time.getNano() == 0
                && (time.getMinute() == 0 || time.getMinute() == 30);
    }
}
