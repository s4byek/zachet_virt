package edu.rutmiit.reservation.auditservice.controller;

import edu.rutmiit.reservation.auditservice.model.AuditEntry;
import edu.rutmiit.reservation.auditservice.storage.AuditStorage;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * REST-контроллер журнала аудита.
 */
@RestController
@RequestMapping("/api/audit")
public class AuditController {

    private final AuditStorage auditStorage;

    public AuditController(AuditStorage auditStorage) {
        this.auditStorage = auditStorage;
    }

    @GetMapping
    @PreAuthorize("hasRole('SERVICE')")
    public Map<String, Object> getAuditLog(@RequestParam(defaultValue = "100") int limit) {
        List<AuditEntry> entries = auditStorage.findLatest(limit);
        return Map.of(
                "totalEntries", auditStorage.count(),
                "showing", entries.size(),
                "entries", entries
        );
    }

    @GetMapping("/operator/info")
    @PreAuthorize("hasRole('OPERATOR')")
    public Map<String, String> operatorInfo() {
        return Map.of("service", "audit-service", "status", "ok");
    }
}
