package edu.rutmiit.reservation.service.model;

import edu.rutmiit.reservation.apicontract.dto.DepositBreakdownResponse;
import edu.rutmiit.reservation.apicontract.dto.ReservationResponse;
import edu.rutmiit.reservation.apicontract.dto.ReservationStatus;
import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "reservations")
public class ReservationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "table_id", nullable = false)
    private RestaurantTableEntity table;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private AppUserEntity owner;

    @Column(name = "guest_name", nullable = false, length = 200)
    private String guestName;
    @Column(nullable = false, length = 30)
    private String phone;
    @Column(length = 255)
    private String email;
    @Column(name = "guests_count", nullable = false)
    private int guestsCount;
    @Column(name = "start_time", nullable = false)
    private LocalDateTime startTime;
    @Column(name = "end_time", nullable = false)
    private LocalDateTime endTime;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ReservationStatus status;

    @Column(name = "deposit_amount", nullable = false)
    private int depositAmount;
    @Embedded
    private DepositSnapshot depositBreakdown;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    protected ReservationEntity() {
    }

    public ReservationEntity(RestaurantTableEntity table, AppUserEntity owner,
                             String guestName, String phone, String email,
                             int guestsCount, LocalDateTime startTime, LocalDateTime endTime,
                             DepositBreakdownResponse depositBreakdown) {
        this.table = table;
        this.owner = owner;
        this.guestName = guestName;
        this.phone = phone;
        this.email = email;
        this.guestsCount = guestsCount;
        this.startTime = startTime;
        this.endTime = endTime;
        this.status = ReservationStatus.PAYMENT_PENDING;
        this.depositAmount = depositBreakdown.getRoundedAmount();
        this.depositBreakdown = new DepositSnapshot(depositBreakdown);
        this.createdAt = LocalDateTime.now();
    }

    public void update(RestaurantTableEntity table, String guestName, String phone, String email,
                       int guestsCount, LocalDateTime startTime, LocalDateTime endTime,
                       DepositBreakdownResponse depositBreakdown) {
        this.table = table;
        this.guestName = guestName;
        this.phone = phone;
        this.email = email;
        this.guestsCount = guestsCount;
        this.startTime = startTime;
        this.endTime = endTime;
        this.status = ReservationStatus.PAYMENT_PENDING;
        this.depositAmount = depositBreakdown.getRoundedAmount();
        this.depositBreakdown = new DepositSnapshot(depositBreakdown);
        this.updatedAt = LocalDateTime.now();
    }

    public void changeStatus(ReservationStatus status) {
        this.status = status;
        this.updatedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public RestaurantTableEntity getTable() {
        return table;
    }

    public AppUserEntity getOwner() {
        return owner;
    }

    public String getGuestName() {
        return guestName;
    }

    public String getPhone() {
        return phone;
    }

    public String getEmail() {
        return email;
    }

    public int getGuestsCount() {
        return guestsCount;
    }

    public LocalDateTime getStartTime() {
        return startTime;
    }

    public LocalDateTime getEndTime() {
        return endTime;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public ReservationResponse toResponse() {
        return ReservationResponse.builder()
                .id(id)
                .table(table.toResponse())
                .guestName(guestName)
                .phone(phone)
                .email(email)
                .guestsCount(guestsCount)
                .startTime(startTime)
                .endTime(endTime)
                .status(status)
                .depositAmount(depositAmount)
                .depositBreakdown(depositBreakdown.toResponse())
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .build();
    }
}
