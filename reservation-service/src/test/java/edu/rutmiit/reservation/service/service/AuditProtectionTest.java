package edu.rutmiit.reservation.service.service;

import edu.rutmiit.reservation.service.config.AuditProtectionSettings;
import edu.rutmiit.reservation.service.exception.AuditUnavailableException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditProtectionTest {
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();

    @Test
    void rejectsWithoutCallingTheDependencyAfterFailures() {
        var protection = new AuditProtection(new AuditProtectionSettings(4, 3, 75, Duration.ofSeconds(30), 2, 1), metrics);
        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> protection.execute(() -> {
                throw new HttpServerErrorException(HttpStatus.SERVICE_UNAVAILABLE);
            })).isInstanceOf(HttpServerErrorException.class);
        }

        assertThatThrownBy(() -> protection.execute(() -> {
            throw new AssertionError("Открытый breaker не должен вызывать аудит");
        })).isInstanceOfSatisfying(AuditUnavailableException.class,
                error -> assertThat(error.getProblemType()).isEqualTo("audit-circuit-open"));
        assertThat(metrics.get("restaurant.audit.breaker.state").tag("state", "open").gauge().value()).isEqualTo(1);
        assertThat(metrics.get("restaurant.audit.protection.rejected").tag("reason", "circuit_open")
                .counter().count()).isEqualTo(1);
        assertThat(metrics.get("restaurant.audit.bulkhead.available").gauge().value()).isEqualTo(1);
    }

    @Test
    void ignoresUpstreamAccessAndInputErrors() {
        var protection = new AuditProtection(new AuditProtectionSettings(3, 1, 75, Duration.ofSeconds(30), 2, 1), metrics);
        for (var status : new HttpStatus[]{HttpStatus.BAD_REQUEST, HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN}) {
            assertThatThrownBy(() -> protection.execute(() -> { throw new HttpClientErrorException(status); }))
                    .isInstanceOf(HttpClientErrorException.class);
            assertThat(metrics.get("restaurant.audit.breaker.state").tag("state", "closed").gauge().value()).isEqualTo(1);
        }
        assertThat(protection.execute(() -> "audit")).isEqualTo("audit");
    }

    @Test
    void rejectsExcessRequestsAndReturnsTheSlotWhenTheReadFinishes() throws Exception {
        var protection = new AuditProtection(new AuditProtectionSettings(3, 1, 75, Duration.ofSeconds(30), 2, 1), metrics);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var first = executor.submit(() -> protection.execute(() -> {
                started.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Слот не освобождён");
                    return "audit";
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(interrupted);
                }
            }));
            try {
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(metrics.get("restaurant.audit.bulkhead.available").gauge().value()).isZero();
                assertThatThrownBy(() -> protection.execute(() -> {
                    throw new AssertionError("Запрос без слота не должен вызывать аудит");
                })).isInstanceOfSatisfying(AuditUnavailableException.class,
                        error -> assertThat(error.getProblemType()).isEqualTo("audit-capacity-limit"));
            } finally {
                release.countDown();
            }
            assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo("audit");
        }
        assertThat(metrics.get("restaurant.audit.bulkhead.available").gauge().value()).isEqualTo(1);
        assertThat(metrics.get("restaurant.audit.protection.rejected").tag("reason", "capacity_limit")
                .counter().count()).isEqualTo(1);
        assertThat(protection.execute(() -> "next")).isEqualTo("next");
    }
}
