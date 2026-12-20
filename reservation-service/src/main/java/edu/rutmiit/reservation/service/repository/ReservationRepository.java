package edu.rutmiit.reservation.service.repository;

import edu.rutmiit.reservation.apicontract.dto.ReservationStatus;
import edu.rutmiit.reservation.service.model.ReservationEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ReservationRepository extends JpaRepository<ReservationEntity, Long> {

    @Override
    @EntityGraph(attributePaths = {"table", "owner"})
    Optional<ReservationEntity> findById(Long id);

    @Override
    @EntityGraph(attributePaths = {"table", "owner"})
    Page<ReservationEntity> findAll(Pageable pageable);

    @EntityGraph(attributePaths = {"table", "owner"})
    Page<ReservationEntity> findByStatus(ReservationStatus status, Pageable pageable);

    @EntityGraph(attributePaths = {"table", "owner"})
    Page<ReservationEntity> findByOwnerUsername(String username, Pageable pageable);

    @EntityGraph(attributePaths = {"table", "owner"})
    Page<ReservationEntity> findByOwnerUsernameAndStatus(String username, ReservationStatus status,
                                                         Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ReservationEntity r join fetch r.table join fetch r.owner where r.id = :id")
    Optional<ReservationEntity> lockById(@Param("id") Long id);

    @Query("""
            select distinct r.table.id from ReservationEntity r
            where r.startTime < :endTime and r.endTime > :startTime
              and r.status in :statuses
              and (:excludedId is null or r.id <> :excludedId)
            """)
    List<Long> findOccupiedTableIds(@Param("startTime") LocalDateTime startTime,
                                    @Param("endTime") LocalDateTime endTime,
                                    @Param("statuses") Collection<ReservationStatus> statuses,
                                    @Param("excludedId") Long excludedId);
}
