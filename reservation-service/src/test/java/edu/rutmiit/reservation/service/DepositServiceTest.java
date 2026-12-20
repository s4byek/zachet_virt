package edu.rutmiit.reservation.service;

import edu.rutmiit.reservation.apicontract.dto.DepositBreakdownResponse;
import edu.rutmiit.reservation.apicontract.dto.DepositCalculationRequest;
import edu.rutmiit.reservation.apicontract.dto.HallType;
import edu.rutmiit.reservation.apicontract.exception.ReservationRuleViolationException;
import edu.rutmiit.reservation.service.event.DepositEventPublisher;
import edu.rutmiit.reservation.service.service.DepositService;
import edu.rutmiit.reservation.service.service.DepositDiagnosticMode;
import edu.rutmiit.reservation.service.service.DepositVisibility;
import edu.rutmiit.reservation.service.service.ReservationRules;
import edu.rutmiit.reservation.service.service.TableService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DepositServiceTest {
    private final TableService tables = mock(TableService.class);
    private final DepositEventPublisher events = mock(DepositEventPublisher.class);
    private final DepositDiagnosticMode diagnostics = new DepositDiagnosticMode();
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final DepositService deposits = new DepositService(tables, new ReservationRules(), events,
            new DepositVisibility(), diagnostics, registry);

    @Test
    void largestAllowedRequestProducesAPositiveAmount() {
        var start = LocalDateTime.of(2026, 11, 14, 0, 0);
        when(tables.countActiveTables()).thenReturn(16);
        when(tables.countOccupiedTables(start, start.plusHours(23).plusMinutes(30))).thenReturn(16);
        var result = deposits.calculate(30, start, start.plusHours(23).plusMinutes(30), HallType.VIP, false);
        assertThat(result.getRoundedAmount()).isPositive().isLessThan(Integer.MAX_VALUE);
        assertThat(result.getRoundedAmount() % 100).isZero();
        assertThat(result.getExplanation()).contains("Коэффициенты", "длительность", "округление");
    }

    @Test
    void rejectsInvalidIntervalsAndGuestCountsBeforeCalculating() {
        var start = LocalDateTime.of(2026, 11, 14, 18, 0);
        assertThatThrownBy(() -> deposits.calculate(2, start, start.plusDays(10), HallType.VIP, false))
                .isInstanceOf(ReservationRuleViolationException.class);
        for (int guests : new int[]{0, -1, 31, Integer.MAX_VALUE}) {
            assertThatThrownBy(() -> deposits.calculate(guests, start, start.plusHours(1), HallType.VIP, false))
                    .isInstanceOf(ReservationRuleViolationException.class);
        }
        verifyNoInteractions(tables, events);
    }

    @Test
    void visitorGetsOnlyAmountWhileInternalEventKeepsTheCalculation() {
        var start = LocalDateTime.of(2026, 11, 14, 18, 0);
        var request = new DepositCalculationRequest(2, start, start.plusHours(1), HallType.MAIN, false);
        var result = deposits.calculate(request);
        assertThat(result.getRoundedAmount()).isPositive();
        assertThat(result.getBaseDeposit()).isNull();
        assertThat(result.getExplanation()).isNull();
        var full = ArgumentCaptor.forClass(DepositBreakdownResponse.class);
        verify(events).publishCalculated(any(), full.capture());
        assertThat(full.getValue().getBaseDeposit()).isEqualTo(1000);
        assertThat(full.getValue().getExplanation()).contains("Базовый депозит");
    }

    @Test
    void countsPreviewOutcomesAndReleasesActiveGaugeAfterFailure() {
        var start = LocalDateTime.of(2026, 11, 14, 18, 0);
        var request = new DepositCalculationRequest(2, start, start.plusHours(1), HallType.MAIN, false);
        deposits.calculate(request);
        diagnostics.change(DepositDiagnosticMode.Mode.FAIL, 30);
        assertThatThrownBy(() -> deposits.calculate(request))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThat(registry.get("deposit.requests").tag("result", "success").counter().count()).isEqualTo(1);
        assertThat(registry.get("deposit.requests").tag("result", "failure").counter().count()).isEqualTo(1);
        assertThat(registry.get("deposit.processing").tag("result", "failure").timer().count()).isEqualTo(1);
        assertThat(registry.get("deposit.active").gauge().value()).isZero();
        verify(events, times(1)).publishCalculated(any(), any());
        // Диагностика предварительной оценки не блокирует внутренний расчёт для брони.
        assertThat(deposits.calculate(2, start, start.plusHours(1), HallType.MAIN, false).getRoundedAmount())
                .isPositive();
        assertThat(registry.get("deposit.requests").tag("result", "success").counter().count()).isEqualTo(1);
    }
}
