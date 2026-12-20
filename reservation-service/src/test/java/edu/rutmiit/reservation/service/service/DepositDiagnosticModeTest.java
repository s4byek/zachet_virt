package edu.rutmiit.reservation.service.service;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DepositDiagnosticModeTest {
    @Test
    void failureExpiresAtTheDeadlineAndCanBeResetWithoutSleeping() {
        var now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
        Clock clock = new Clock() {
            public ZoneId getZone() { return ZoneOffset.UTC; }
            public Clock withZone(ZoneId zone) { return this; }
            public Instant instant() { return now.get(); }
        };
        var mode = new DepositDiagnosticMode(clock);
        mode.change(DepositDiagnosticMode.Mode.FAIL, 2);
        assertThatThrownBy(mode::beforeCall).isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        now.set(now.get().plusSeconds(2));
        assertThat(mode.current().mode()).isEqualTo(DepositDiagnosticMode.Mode.NORMAL);
        mode.beforeCall();
        mode.change(DepositDiagnosticMode.Mode.SLOW, 10);
        mode.change(DepositDiagnosticMode.Mode.NORMAL, 1);
        assertThat(mode.current().mode()).isEqualTo(DepositDiagnosticMode.Mode.NORMAL);
    }

    @Test
    void rejectsUnboundedDiagnosticDuration() {
        var mode = new DepositDiagnosticMode();
        for (int seconds : new int[]{0, 121}) {
            assertThatThrownBy(() -> mode.change(DepositDiagnosticMode.Mode.FAIL, seconds))
                    .isInstanceOfSatisfying(ResponseStatusException.class,
                            error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        }
    }
}
