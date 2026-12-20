package edu.rutmiit.reservation.service.service;

import edu.rutmiit.reservation.apicontract.dto.*;
import edu.rutmiit.reservation.apicontract.exception.ResourceNotFoundException;
import edu.rutmiit.reservation.apicontract.exception.ReservationRuleViolationException;
import edu.rutmiit.reservation.service.config.ReservationAccess;
import edu.rutmiit.reservation.service.event.ReservationEventPublisher;
import edu.rutmiit.reservation.service.model.ReservationEntity;
import edu.rutmiit.reservation.service.model.RestaurantTableEntity;
import edu.rutmiit.reservation.service.repository.ReservationRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@PreAuthorize("hasAnyRole('USER', 'OPERATOR')")
public class ReservationService {

    private final ReservationRepository reservations;
    private final TableService tableService;
    private final DepositService depositService;
    private final ReservationRules rules;
    private final ReservationEventPublisher eventPublisher;
    private final ReservationAccess access;
    private final DepositVisibility visibility;

    public ReservationService(ReservationRepository reservations, TableService tableService,
                              DepositService depositService, ReservationRules rules,
                              ReservationEventPublisher eventPublisher, ReservationAccess access,
                              DepositVisibility visibility) {
        this.reservations = reservations;
        this.tableService = tableService;
        this.depositService = depositService;
        this.rules = rules;
        this.eventPublisher = eventPublisher;
        this.access = access;
        this.visibility = visibility;
    }

    @Transactional(readOnly = true)
    public ReservationResponse findById(Long id) {
        return reservations.findById(id)
                .map(reservation -> {
                    access.requireOwnerOrOperator(reservation);
                    return visibility.forReservation(reservation.toResponse());
                })
                .orElseThrow(() -> new ResourceNotFoundException("Reservation", id));
    }

    @Transactional(readOnly = true)
    public PagedResponse<ReservationResponse> findAll(ReservationStatus status, int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ReservationRuleViolationException("Page must be non-negative and size must be between 1 and 100");
        }
        PageRequest pageable = PageRequest.of(page, size, Sort.by("id").ascending());
        Page<ReservationEntity> result;
        if (access.isOperator()) {
            result = status == null ? reservations.findAll(pageable) : reservations.findByStatus(status, pageable);
        } else {
            String username = access.username();
            result = status == null
                    ? reservations.findByOwnerUsername(username, pageable)
                    : reservations.findByOwnerUsernameAndStatus(username, status, pageable);
        }
        return new PagedResponse<>(result.getContent().stream().map(reservation -> visibility.forReservation(reservation.toResponse())).toList(),
                page, size, result.getTotalElements(), result.getTotalPages(), result.isLast());
    }

    @Transactional
    public ReservationResponse create(ReservationRequest request) {
        rules.validateInterval(request.startTime(), request.endTime());
        RestaurantTableEntity table = tableService.chooseBestTable(
                request.startTime(), request.endTime(), request.guestsCount(),
                request.hallType(), request.nearWindow());
        DepositBreakdownResponse breakdown = depositService.calculate(
                request.guestsCount(), request.startTime(), request.endTime(),
                table.getHallType(), table.isNearWindow());

        ReservationEntity entity = reservations.saveAndFlush(new ReservationEntity(
                table, access.currentUser(), request.guestName(), request.phone(), request.email(),
                request.guestsCount(), request.startTime(), request.endTime(), breakdown));
        ReservationResponse response = entity.toResponse();
        eventPublisher.publishCreated(response);
        return visibility.forReservation(response);
    }

    @Transactional
    public ReservationResponse update(Long id, UpdateReservationRequest request) {
        rules.validateInterval(request.startTime(), request.endTime());
        tableService.lockTablesForWrite();
        ReservationEntity existing = lockedReservation(id);
        access.requireOwnerOrOperator(existing);
        requireEditable(existing);
        return updateDetails(existing, request.guestName(), request.phone(), request.email(),
                request.guestsCount(), request.startTime(), request.endTime(),
                request.hallType(), request.nearWindow());
    }

    @Transactional
    public ReservationResponse patch(Long id, PatchReservationRequest request) {
        tableService.lockTablesForWrite();
        ReservationEntity existing = lockedReservation(id);
        access.requireOwnerOrOperator(existing);
        requireEditable(existing);

        String guestName = request.guestName() != null ? request.guestName() : existing.getGuestName();
        String phone = request.phone() != null ? request.phone() : existing.getPhone();
        String email = request.email() != null ? request.email() : existing.getEmail();
        int guestsCount = request.guestsCount() != null ? request.guestsCount() : existing.getGuestsCount();
        LocalDateTime startTime = request.startTime() != null ? request.startTime() : existing.getStartTime();
        LocalDateTime endTime = request.endTime() != null ? request.endTime() : existing.getEndTime();
        HallType hallType = request.hallType() != null ? request.hallType() : existing.getTable().getHallType();
        Boolean nearWindow = request.nearWindow() != null ? request.nearWindow() : existing.getTable().isNearWindow();

        rules.validateInterval(startTime, endTime);
        return updateDetails(existing, guestName, phone, email, guestsCount,
                startTime, endTime, hallType, nearWindow);
    }

    @Transactional
    public ReservationResponse pay(Long id) {
        ReservationEntity existing = lockedReservation(id);
        access.requireOwnerOrOperator(existing);
        if (existing.getStatus() == ReservationStatus.CONFIRMED) {
            return visibility.forReservation(existing.toResponse());
        }
        if (existing.getStatus() != ReservationStatus.PAYMENT_PENDING) {
            throw new ReservationRuleViolationException("Only a pending reservation can be paid");
        }
        existing.changeStatus(ReservationStatus.CONFIRMED);
        ReservationResponse response = reservations.saveAndFlush(existing).toResponse();
        eventPublisher.publishPaid(response);
        return visibility.forReservation(response);
    }

    @Transactional
    public ReservationResponse cancel(Long id) {
        ReservationEntity existing = lockedReservation(id);
        access.requireOwnerOrOperator(existing);
        if (existing.getStatus() == ReservationStatus.CANCELLED) {
            return visibility.forReservation(existing.toResponse());
        }
        if (existing.getStatus() == ReservationStatus.EXPIRED) {
            throw new ReservationRuleViolationException("Expired reservation cannot be cancelled");
        }
        existing.changeStatus(ReservationStatus.CANCELLED);
        ReservationResponse response = reservations.saveAndFlush(existing).toResponse();
        eventPublisher.publishCancelled(response);
        return visibility.forReservation(response);
    }

    private ReservationResponse updateDetails(ReservationEntity existing, String guestName, String phone,
                                              String email, int guestsCount, LocalDateTime startTime,
                                              LocalDateTime endTime, HallType hallType, Boolean nearWindow) {
        RestaurantTableEntity table = tableService.chooseBestTableExcludingReservation(
                existing.getId(), startTime, endTime, guestsCount, hallType, nearWindow);
        DepositBreakdownResponse breakdown = depositService.calculateExcludingReservation(
                guestsCount, startTime, endTime, table.getHallType(), table.isNearWindow(), existing.getId());
        existing.update(table, guestName, phone, email, guestsCount, startTime, endTime, breakdown);
        return visibility.forReservation(reservations.saveAndFlush(existing).toResponse());
    }

    private ReservationEntity lockedReservation(Long id) {
        return reservations.lockById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation", id));
    }

    private void requireEditable(ReservationEntity reservation) {
        if (reservation.getStatus() != ReservationStatus.PAYMENT_PENDING) {
            throw new ReservationRuleViolationException("Only a pending reservation can be updated");
        }
    }
}
