package edu.rutmiit.reservation.service.service;

import edu.rutmiit.reservation.service.config.AuditProtectionSettings;
import edu.rutmiit.reservation.service.exception.AuditUnavailableException;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

@Component
public class AuditProtection {
    private static final Logger log = LoggerFactory.getLogger(AuditProtection.class);
    private final Bulkhead bulkhead;
    private final CircuitBreaker breaker;
    private final Counter capacityRejections;
    private final Counter circuitRejections;

    public AuditProtection(AuditProtectionSettings settings, MeterRegistry registry) {
        bulkhead = Bulkhead.of("audit", BulkheadConfig.custom()
                .maxConcurrentCalls(settings.maxConcurrentCalls())
                .maxWaitDuration(Duration.ZERO)
                .build());
        breaker = CircuitBreaker.of("audit", CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(settings.windowSize())
                .minimumNumberOfCalls(settings.minimumCalls())
                .failureRateThreshold(settings.failureRateThreshold())
                .waitDurationInOpenState(settings.openWait())
                .permittedNumberOfCallsInHalfOpenState(settings.halfOpenCalls())
                .automaticTransitionFromOpenToHalfOpenEnabled(false)
                .ignoreException(failure -> !isDependencyFailure(failure))
                .build());

        capacityRejections = registry.counter("restaurant.audit.protection.rejected", "reason", "capacity_limit");
        circuitRejections = registry.counter("restaurant.audit.protection.rejected", "reason", "circuit_open");
        Gauge.builder("restaurant.audit.bulkhead.available", bulkhead,
                value -> value.getMetrics().getAvailableConcurrentCalls()).register(registry);
        Gauge.builder("restaurant.audit.bulkhead.limit", bulkhead,
                value -> settings.maxConcurrentCalls()).register(registry);
        for (var state : List.of(CircuitBreaker.State.CLOSED, CircuitBreaker.State.OPEN, CircuitBreaker.State.HALF_OPEN)) {
            Gauge.builder("restaurant.audit.breaker.state", breaker, value -> value.getState() == state ? 1 : 0)
                    .tag("state", stateLabel(state)).register(registry);
        }
        breaker.getEventPublisher().onStateTransition(event -> {
            String from = stateLabel(event.getStateTransition().getFromState());
            String to = stateLabel(event.getStateTransition().getToState());
            registry.counter("restaurant.audit.breaker.transitions", "from", from, "to", to).increment();
            log.atInfo().addKeyValue("event", "audit.breaker.transition")
                    .addKeyValue("from", from).addKeyValue("to", to)
                    .log("Изменилось состояние защиты журнала аудита");
        });
    }

    public <T> T execute(Supplier<T> request) {
        try {
            // Слот занят до завершения всей операции. Breaker учитывает итог чтения после повторов.
            return bulkhead.executeSupplier(() -> breaker.executeSupplier(request));
        } catch (BulkheadFullException full) {
            throw rejected(capacityRejections, "audit-capacity-limit",
                    "Журнал аудита занят. Попробуйте снова чуть позже.", full);
        } catch (CallNotPermittedException open) {
            throw rejected(circuitRejections, "audit-circuit-open",
                    "Журнал аудита временно недоступен. Попробуйте снова чуть позже.", open);
        }
    }

    private static boolean isDependencyFailure(Throwable failure) {
        if (Thread.currentThread().isInterrupted()) return false;
        if (failure instanceof RestClientResponseException response) {
            return response.getStatusCode().is5xxServerError() || response.getStatusCode().value() == 429;
        }
        return failure instanceof TimeBudget.Exhausted
                || (failure instanceof RestClientException && HttpFailures.retryable(failure));
    }

    private static AuditUnavailableException rejected(Counter counter, String problemType, String detail,
                                                       RuntimeException cause) {
        counter.increment();
        log.atWarn().addKeyValue("event", "audit.protection.rejected")
                .addKeyValue("reason", problemType).log(detail);
        return new AuditUnavailableException(problemType, detail, cause);
    }

    private static String stateLabel(CircuitBreaker.State state) {
        return state.name().toLowerCase(Locale.ROOT);
    }
}
