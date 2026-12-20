package edu.rutmiit.reservation.service.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("audit.protection")
public record AuditProtectionSettings(int windowSize, int minimumCalls, float failureRateThreshold,
                                      Duration openWait, int halfOpenCalls, int maxConcurrentCalls) {
    public AuditProtectionSettings {
        if (minimumCalls < 1 || windowSize < minimumCalls
                || !Float.isFinite(failureRateThreshold) || failureRateThreshold <= 0 || failureRateThreshold > 100
                || openWait == null || openWait.isNegative() || openWait.isZero()
                || halfOpenCalls < 1 || maxConcurrentCalls < 1) {
            throw new IllegalArgumentException("Некорректные параметры audit.protection");
        }
    }
}
