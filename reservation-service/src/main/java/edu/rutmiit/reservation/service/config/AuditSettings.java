package edu.rutmiit.reservation.service.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("audit.service")
public record AuditSettings(String url, Duration poolTimeout, Duration connectTimeout, Duration readTimeout,
                            Duration budget, Duration reserve, int maxAttempts, Duration initialWait,
                            Duration maxWait, double jitter) {
    public AuditSettings {
        if (url == null || poolTimeout == null || connectTimeout == null || readTimeout == null
                || budget == null || reserve == null || initialWait == null || maxWait == null) {
            throw new IllegalArgumentException("Все параметры клиента аудита обязательны");
        }
        if (poolTimeout.isNegative() || poolTimeout.isZero() || connectTimeout.isNegative()
                || connectTimeout.isZero() || readTimeout.isNegative() || readTimeout.isZero()
                || budget.isNegative() || budget.isZero() || reserve.isNegative() || initialWait.isNegative()
                || maxWait.compareTo(initialWait) < 0 || maxAttempts < 1 || maxAttempts > 2
                || !Double.isFinite(jitter) || jitter < 0 || jitter > 1) {
            throw new IllegalArgumentException("Некорректные ограничения клиента аудита");
        }
    }

    public Duration attemptAllowance() {
        return poolTimeout.plus(connectTimeout).plus(readTimeout);
    }
}
