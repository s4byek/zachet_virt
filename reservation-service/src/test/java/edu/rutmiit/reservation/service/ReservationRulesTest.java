package edu.rutmiit.reservation.service;

import edu.rutmiit.reservation.apicontract.exception.ReservationRuleViolationException;
import edu.rutmiit.reservation.service.service.ReservationRules;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReservationRulesTest {
    private final ReservationRules rules = new ReservationRules();

    @Test
    void acceptsIntervalsWithinOneCalendarDay() {
        var start = LocalDateTime.of(2026, 11, 14, 0, 0);
        assertThatCode(() -> rules.validateInterval(start, start.plusMinutes(30))).doesNotThrowAnyException();
        assertThatCode(() -> rules.validateInterval(start, start.plusHours(23).plusMinutes(30)))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsMidnightAndVeryLongIntervals() {
        var start = LocalDateTime.of(2026, 11, 14, 23, 30);
        for (var end : new LocalDateTime[]{start.plusMinutes(30), start.plusDays(1),
                LocalDateTime.of(999999999, 12, 31, 23, 30)}) {
            assertThatThrownBy(() -> rules.validateInterval(start, end))
                    .isInstanceOf(ReservationRuleViolationException.class)
                    .hasMessageContaining("одного календарного дня");
        }
    }

    @Test
    void keepsMinimumDurationAndHalfHourSteps() {
        var start = LocalDateTime.of(2026, 11, 14, 18, 0);
        assertThatThrownBy(() -> rules.validateInterval(start, start.plusMinutes(15)))
                .isInstanceOf(ReservationRuleViolationException.class);
        assertThatThrownBy(() -> rules.validateInterval(start.plusMinutes(5), start.plusHours(1)))
                .isInstanceOf(ReservationRuleViolationException.class);
    }
}
