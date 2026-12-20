package edu.rutmiit.reservation.auditservice.model;

import java.time.Instant;


public record AuditEntry(
        long sequenceNumber,
        String eventId,
        String eventType,
        String source,
        Instant eventTimestamp,
        Instant receivedAt,
        String description
) {}
