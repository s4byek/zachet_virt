package edu.rutmiit.reservation.service.model;

import edu.rutmiit.reservation.apicontract.dto.DepositBreakdownResponse;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public class DepositSnapshot {

    @Column(name = "base_deposit", nullable = false)
    private int baseDeposit;
    @Column(name = "day_multiplier", nullable = false)
    private double dayMultiplier;
    @Column(name = "occupancy_multiplier", nullable = false)
    private double occupancyMultiplier;
    @Column(name = "duration_multiplier", nullable = false)
    private double durationMultiplier;
    @Column(name = "placement_multiplier", nullable = false)
    private double placementMultiplier;
    @Column(name = "guest_multiplier", nullable = false)
    private double guestMultiplier;
    @Column(name = "final_multiplier", nullable = false)
    private double finalMultiplier;
    @Column(name = "occupied_tables", nullable = false)
    private int occupiedTables;
    @Column(name = "total_tables", nullable = false)
    private int totalTables;
    @Column(name = "occupancy_percent", nullable = false)
    private double occupancyPercent;
    @Column(name = "raw_amount", nullable = false)
    private int rawAmount;
    @Column(name = "rounded_amount", nullable = false)
    private int roundedAmount;

    protected DepositSnapshot() {
    }

    public DepositSnapshot(DepositBreakdownResponse value) {
        baseDeposit = value.getBaseDeposit();
        dayMultiplier = value.getDayMultiplier();
        occupancyMultiplier = value.getOccupancyMultiplier();
        durationMultiplier = value.getDurationMultiplier();
        placementMultiplier = value.getPlacementMultiplier();
        guestMultiplier = value.getGuestMultiplier();
        finalMultiplier = value.getFinalMultiplier();
        occupiedTables = value.getOccupiedTables();
        totalTables = value.getTotalTables();
        occupancyPercent = value.getOccupancyPercent();
        rawAmount = value.getRawAmount();
        roundedAmount = value.getRoundedAmount();
    }

    public DepositBreakdownResponse toResponse() {
        return DepositBreakdownResponse.builder()
                .baseDeposit(baseDeposit)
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
}
