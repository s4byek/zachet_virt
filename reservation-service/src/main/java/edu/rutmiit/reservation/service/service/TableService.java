package edu.rutmiit.reservation.service.service;

import edu.rutmiit.reservation.apicontract.dto.*;
import edu.rutmiit.reservation.apicontract.exception.NoAvailableTableException;
import edu.rutmiit.reservation.apicontract.exception.ResourceNotFoundException;
import edu.rutmiit.reservation.apicontract.exception.ReservationRuleViolationException;
import edu.rutmiit.reservation.service.model.RestaurantTableEntity;
import edu.rutmiit.reservation.service.repository.ReservationRepository;
import edu.rutmiit.reservation.service.repository.RestaurantTableRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class TableService {

    private static final List<ReservationStatus> BLOCKING_STATUSES = List.of(
            ReservationStatus.CREATED, ReservationStatus.PAYMENT_PENDING, ReservationStatus.CONFIRMED);

    private final RestaurantTableRepository tables;
    private final ReservationRepository reservations;
    private final ReservationRules rules;

    public TableService(RestaurantTableRepository tables, ReservationRepository reservations, ReservationRules rules) {
        this.tables = tables;
        this.reservations = reservations;
        this.rules = rules;
    }

    public RestaurantTableResponse findById(Long id) {
        return tables.findById(id)
                .map(RestaurantTableEntity::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Table", id));
    }

    public PagedResponse<RestaurantTableResponse> findAll(HallType hallType, Boolean nearWindow, int page, int size) {
        List<RestaurantTableResponse> matching = tables.findByActiveTrueOrderByCapacityAscNumberAsc().stream()
                .filter(t -> hallType == null || hallType == t.getHallType())
                .filter(t -> nearWindow == null || nearWindow == t.isNearWindow())
                .map(RestaurantTableEntity::toResponse)
                .toList();
        return page(matching, page, size);
    }

    public PagedResponse<RestaurantTableResponse> findAvailable(LocalDateTime startTime, LocalDateTime endTime,
                                                                int guestsCount, HallType hallType,
                                                                Boolean nearWindow, int page, int size) {
        rules.validateInterval(startTime, endTime);
        List<RestaurantTableResponse> available = availableTables(
                tables.findByActiveTrueOrderByCapacityAscNumberAsc(),
                startTime, endTime, guestsCount, hallType, nearWindow, null).stream()
                .map(RestaurantTableEntity::toResponse)
                .toList();
        return page(available, page, size);
    }

    public RestaurantTableEntity chooseBestTable(LocalDateTime startTime, LocalDateTime endTime,
                                                 int guestsCount, HallType hallType, Boolean nearWindow) {
        return chooseBestTableExcludingReservation(null, startTime, endTime, guestsCount, hallType, nearWindow);
    }

    public void lockTablesForWrite() {
        tables.lockActiveTables();
    }

    public RestaurantTableEntity chooseBestTableExcludingReservation(Long reservationId, LocalDateTime startTime,
                                                                     LocalDateTime endTime, int guestsCount,
                                                                     HallType hallType, Boolean nearWindow) {
        // Создание и изменение брони берут одинаковые блокировки до проверки пересечений.
        List<RestaurantTableEntity> lockedTables = tables.lockActiveTables();
        return availableTables(lockedTables, startTime, endTime, guestsCount, hallType, nearWindow, reservationId)
                .stream()
                .findFirst()
                .orElseThrow(NoAvailableTableException::new);
    }

    public int countActiveTables() {
        return tables.findByActiveTrueOrderByCapacityAscNumberAsc().size();
    }

    public int countOccupiedTables(LocalDateTime startTime, LocalDateTime endTime) {
        return occupiedTableIds(startTime, endTime, null).size();
    }

    public int countOccupiedTablesExcludingReservation(LocalDateTime startTime, LocalDateTime endTime, Long reservationId) {
        return occupiedTableIds(startTime, endTime, reservationId).size();
    }

    private List<RestaurantTableEntity> availableTables(List<RestaurantTableEntity> candidates,
                                                        LocalDateTime startTime, LocalDateTime endTime,
                                                        int guestsCount, HallType hallType, Boolean nearWindow,
                                                        Long excludedReservationId) {
        Set<Long> occupied = occupiedTableIds(startTime, endTime, excludedReservationId);
        return candidates.stream()
                .filter(t -> t.getCapacity() >= guestsCount)
                .filter(t -> hallType == null || hallType == t.getHallType())
                .filter(t -> nearWindow == null || nearWindow == t.isNearWindow())
                .filter(t -> !occupied.contains(t.getId()))
                .toList();
    }

    private Set<Long> occupiedTableIds(LocalDateTime startTime, LocalDateTime endTime, Long excludedReservationId) {
        return reservations.findOccupiedTableIds(startTime, endTime, BLOCKING_STATUSES, excludedReservationId)
                .stream()
                .collect(Collectors.toSet());
    }

    private <T> PagedResponse<T> page(List<T> all, int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ReservationRuleViolationException("Page must be non-negative and size must be between 1 and 100");
        }
        int totalElements = all.size();
        int totalPages = (int) Math.ceil((double) totalElements / size);
        int from = (int) Math.min((long) page * size, totalElements);
        int to = Math.min(from + size, totalElements);
        return new PagedResponse<>(all.subList(from, to), page, size, totalElements, totalPages,
                totalPages == 0 || page >= totalPages - 1);
    }
}
