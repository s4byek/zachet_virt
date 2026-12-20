package edu.rutmiit.reservation.service.controllers;

import edu.rutmiit.reservation.service.service.AuditClient;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class OperatorAuditController {

    private final AuditClient audit;

    public OperatorAuditController(AuditClient audit) {
        this.audit = audit;
    }

    @GetMapping(value = "/api/operator/audit", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('OPERATOR')")
    public ResponseEntity<String> getAuditLog(@RequestParam(defaultValue = "20") int limit) {
        return ResponseEntity.ok(audit.latest(limit));
    }
}
