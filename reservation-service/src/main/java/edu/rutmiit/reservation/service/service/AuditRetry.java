package edu.rutmiit.reservation.service.service;

import edu.rutmiit.reservation.service.config.AuditSettings;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

@Component

public class AuditRetry {
    private static final Logger log = LoggerFactory.getLogger(AuditRetry.class);
    private final AuditSettings settings;
    private final LongSupplier ticker;
    private final RetryDelay delays;
    private final Map<String, Counter> attempts;
    private final Map<String, Counter> operations;
    private final Counter retries;

    @Autowired
    public AuditRetry(AuditSettings settings, MeterRegistry registry) {
        this(settings, registry, System::nanoTime,
                new RetryDelay(settings, Clock.systemUTC(), () -> ThreadLocalRandom.current().nextDouble()));
    }

    AuditRetry(AuditSettings settings, MeterRegistry registry,
                        LongSupplier ticker, RetryDelay delays) {
        this.settings = settings;
        this.ticker = ticker;
        this.delays = delays;
        attempts = counters(registry, "restaurant.audit.attempts",
                "success", "timeout", "connection", "http_retryable", "rejected", "interrupted", "other");
        operations = counters(registry, "restaurant.audit.operations", "success", "failure", "budget_exhausted");
        retries = registry.counter("restaurant.audit.retries");
    }

    private static Map<String, Counter> counters(MeterRegistry registry, String name, String... results) {
        var counters = new HashMap<String, Counter>();
        for (String result : results) { counters.put(result, registry.counter(name, "result", result)); }
        return Map.copyOf(counters);
    }

    // Применяется исключительно к одному безопасному GET, не к произвольным POST-командам.
    public <T> T execute(Supplier<T> request) {
        var budget = new TimeBudget(settings.budget(), ticker);
        var number = new AtomicInteger();
        var wait = new AtomicLong();
        var refusedByBudget = new AtomicBoolean();
        // Retry и его замыкания принадлежат одному вызову. Метрики общие и потокобезопасные.
        var config = RetryConfig.<T>custom()
                .maxAttempts(settings.maxAttempts())
                .retryOnException(failure -> {
                    if (number.get() >= settings.maxAttempts()) { return false; }
                    if (!HttpFailures.retryable(failure)) { return false; }
                    long delay = delays.millis(number.get(), failure);
                    boolean fits = budget.fits(settings.attemptAllowance(), settings.reserve(), delay);
                    refusedByBudget.set(!fits);
                    wait.set(delay);
                    return fits;
                })
                .intervalBiFunction((attempt, result) -> wait.get())
                .build();
        var retry = Retry.of("audit", config);
        retry.getEventPublisher().onRetry(event -> {
            log.atWarn().addKeyValue("event", "audit.retry")
                    .addKeyValue("attempt", number.get() + 1).addKeyValue("delayMs", wait.get())
                    .log("Повтор безопасного чтения аудита");
        });
        try {
            T response = retry.executeSupplier(() -> {
                if (!budget.fits(settings.attemptAllowance(), settings.reserve(), 0)) {
                    throw new TimeBudget.Exhausted();
                }
                int attempt = number.incrementAndGet();
                if (attempt > 1) retries.increment();
                log.atInfo().addKeyValue("event", "audit.attempt")
                        .addKeyValue("attempt", attempt).log("Вызов аудита");
                try {
                    T value = request.get();
                    attempts.get("success").increment();
                    return value;
                } catch (RuntimeException failure) {
                    String result = HttpFailures.result(failure);
                    attempts.get(result).increment();
                    log.atWarn().addKeyValue("event", "audit.attempt.failed")
                            .addKeyValue("attempt", attempt).addKeyValue("outcome", result)
                            .log("Попытка чтения аудита завершилась ошибкой");
                    throw failure;
                }
            });
            operations.get("success").increment();
            return response;
        } catch (RuntimeException failure) {
            boolean noBudget = refusedByBudget.get() || failure instanceof TimeBudget.Exhausted;
            operations.get(noBudget ? "budget_exhausted" : "failure").increment();
            if (noBudget) { throw new TimeBudget.Exhausted(); }
            throw failure;
        }
    }
}
