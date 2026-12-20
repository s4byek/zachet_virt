package edu.rutmiit.reservation.service.service;

import edu.rutmiit.reservation.apicontract.dto.*;
import edu.rutmiit.reservation.service.event.DepositEventPublisher;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;


@Service
public class DepositService {

    private static final int BASE_DEPOSIT = 1000;
    private static final Logger log = LoggerFactory.getLogger(DepositService.class);

    private final TableService tableService;
    private final ReservationRules rules;
    private final DepositVisibility visibility;
    private final DepositEventPublisher eventPublisher;
    private final DepositDiagnosticMode diagnostics;
    private final MeterRegistry registry;
    private final AtomicInteger active = new AtomicInteger();
    private final Map<String, Counter> requests;
    private final Map<String, Timer> durations;

    public DepositService(TableService tableService, ReservationRules rules, DepositEventPublisher eventPublisher,
                          DepositVisibility visibility, DepositDiagnosticMode diagnostics, MeterRegistry registry) {
        this.tableService = tableService;
        this.rules = rules;
        this.visibility = visibility;
        this.eventPublisher = eventPublisher;
        this.diagnostics = diagnostics;
        this.registry = registry;
        requests = Map.of(
                "success", registry.counter("deposit.requests", "result", "success"),
                "failure", registry.counter("deposit.requests", "result", "failure"));
        durations = Map.of("success", timer("success"), "failure", timer("failure"));
        Gauge.builder("deposit.active", active, AtomicInteger::get)
                .description("Currently executing deposit previews")
                .register(registry);
    }

    private Timer timer(String result) {
        return Timer.builder("deposit.processing")
                .description("Deposit preview time, excluding HTTP and authentication")
                .tag("result", result)
                .serviceLevelObjectives(Duration.ofMillis(500), Duration.ofSeconds(1))
                .publishPercentileHistogram()
                .register(registry);
    }

    public DepositBreakdownResponse calculate(DepositCalculationRequest request) {
        active.incrementAndGet();
        Timer.Sample sample = Timer.start(registry);
        String result = "failure";
        try {
            diagnostics.beforeCall();
            DepositBreakdownResponse breakdown = calculate(
                    request.guestsCount(), request.startTime(), request.endTime(),
                    request.hallType(), request.nearWindow());
            eventPublisher.publishCalculated(request, breakdown);
            DepositBreakdownResponse response = visibility.forCalculation(breakdown);
            result = "success";
            log.atInfo().addKeyValue("event", "deposit.calculation.completed")
                    .addKeyValue("outcome", result).log("Deposit preview completed");
            return response;
        } catch (RuntimeException failure) {
            log.atWarn().addKeyValue("event", "deposit.calculation.failed")
                    .addKeyValue("outcome", result)
                    .addKeyValue("failureType", failure.getClass().getSimpleName())
                    .log("Deposit preview failed");
            throw failure;
        } finally {
            sample.stop(durations.get(result));
            requests.get(result).increment();
            active.decrementAndGet();
        }
    }

    public DepositBreakdownResponse calculate(int guestsCount, LocalDateTime startTime, LocalDateTime endTime,
                                              HallType hallType, Boolean nearWindow) {
        return calculate(guestsCount, startTime, endTime, hallType, nearWindow, null);
    }

    public DepositBreakdownResponse calculateExcludingReservation(int guestsCount, LocalDateTime startTime,
                                                                  LocalDateTime endTime, HallType hallType,
                                                                  Boolean nearWindow, Long reservationId) {
        return calculate(guestsCount, startTime, endTime, hallType, nearWindow, reservationId);
    }

    private DepositBreakdownResponse calculate(int guestsCount, LocalDateTime startTime, LocalDateTime endTime,
                                               HallType hallType, Boolean nearWindow, Long excludedReservationId) {
        rules.validateInterval(startTime, endTime);
        rules.validateGuestsCount(guestsCount);

        HallType effectiveHallType = hallType != null ? hallType : HallType.MAIN;
        boolean effectiveNearWindow = Boolean.TRUE.equals(nearWindow);

        double dayMultiplier = isWeekend(startTime) ? 1.5 : 1.0;

        int totalTables = tableService.countActiveTables();
        int occupiedTables = excludedReservationId == null
                ? tableService.countOccupiedTables(startTime, endTime)
                : tableService.countOccupiedTablesExcludingReservation(startTime, endTime, excludedReservationId);
        double occupancyPercent = totalTables == 0 ? 0.0 : ((double) occupiedTables / totalTables) * 100.0;
        double occupancyMultiplier = occupancyMultiplier(occupancyPercent);

        double durationMultiplier = durationMultiplier(startTime, endTime);
        double placementMultiplier = placementMultiplier(effectiveHallType, effectiveNearWindow);
        double guestMultiplier = guestsCount >= 3 ? guestsCount : 1.0;

        double finalMultiplier = dayMultiplier
                * occupancyMultiplier
                * durationMultiplier
                * placementMultiplier
                * guestMultiplier;

        int rawAmount = (int) Math.ceil(BASE_DEPOSIT * finalMultiplier);
        int roundedAmount = roundUpToHundreds(rawAmount);

        return DepositBreakdownResponse.builder()
                .baseDeposit(BASE_DEPOSIT)
                .dayMultiplier(dayMultiplier)
                .occupancyMultiplier(occupancyMultiplier)
                .durationMultiplier(durationMultiplier)
                .placementMultiplier(placementMultiplier)
                .guestMultiplier(guestMultiplier)
                .finalMultiplier(finalMultiplier)
                .occupiedTables(occupiedTables)
                .totalTables(totalTables)
                .occupancyPercent(occupancyPercent)
                .rawAmount(rawAmount)
                .roundedAmount(roundedAmount)
                .build();
    }

    private boolean isWeekend(LocalDateTime startTime) {
        DayOfWeek day = startTime.getDayOfWeek();
        return day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY;
    }

    private double occupancyMultiplier(double occupancyPercent) {
        if (occupancyPercent >= 90.0) {
            return 2.0;
        }
        if (occupancyPercent >= 80.0) {
            return 1.5;
        }
        if (occupancyPercent >= 70.0) {
            return 1.25;
        }
        return 1.0;
    }

    // После первого часа каждый начатый дополнительный час увеличивает коэффициент.
    private double durationMultiplier(LocalDateTime startTime, LocalDateTime endTime) {
        long minutes = Duration.between(startTime, endTime).toMinutes();
        if (minutes <= 60) {
            return 1.0;
        }
        long minutesOverFirstHour = minutes - 60;
        long extraHours = (long) Math.ceil(minutesOverFirstHour / 60.0);
        return Math.pow(1.2, extraHours);
    }

    private double placementMultiplier(HallType hallType, boolean nearWindow) {
        if (hallType == HallType.VIP) {
            return 3.0;
        }
        if (nearWindow) {
            return 1.25;
        }
        return 1.0;
    }

    private int roundUpToHundreds(int amount) {
        return ((amount + 99) / 100) * 100;
    }
}
