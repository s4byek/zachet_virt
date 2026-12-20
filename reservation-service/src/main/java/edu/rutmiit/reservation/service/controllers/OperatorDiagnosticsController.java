package edu.rutmiit.reservation.service.controllers;

import edu.rutmiit.reservation.service.repository.ReservationRepository;
import edu.rutmiit.reservation.service.service.TableService;
import edu.rutmiit.reservation.service.service.DepositDiagnosticMode;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class OperatorDiagnosticsController {

    private final ReservationRepository reservations;
    private final TableService tables;
    private final DepositDiagnosticMode deposits;

    public OperatorDiagnosticsController(ReservationRepository reservations, TableService tables,
                                         DepositDiagnosticMode deposits) {
        this.reservations = reservations;
        this.tables = tables;
        this.deposits = deposits;
    }

    @GetMapping("/api/operator/diagnostics")
    @PreAuthorize("hasRole('OPERATOR')")
    public Map<String, Number> diagnostics() {
        return Map.of(
                "activeTables", tables.countActiveTables(),
                "reservations", reservations.count()
        );
    }

    @GetMapping("/api/operator/diagnostics/deposit")
    @PreAuthorize("hasRole('OPERATOR')")
    public DepositDiagnosticMode.Setting depositMode() {
        return deposits.current();
    }

    @PutMapping("/api/operator/diagnostics/deposit")
    @PreAuthorize("hasRole('OPERATOR')")
    public DepositDiagnosticMode.Setting changeDepositMode(
            @RequestParam DepositDiagnosticMode.Mode mode,
            @RequestParam(defaultValue = "90") int seconds) {
        return deposits.change(mode, seconds);
    }
}
