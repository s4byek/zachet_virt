package edu.rutmiit.reservation.service.repository;

import edu.rutmiit.reservation.service.model.RestaurantTableEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface RestaurantTableRepository extends JpaRepository<RestaurantTableEntity, Long> {

    List<RestaurantTableEntity> findByActiveTrueOrderByCapacityAscNumberAsc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from RestaurantTableEntity t where t.active = true order by t.capacity, t.number")
    List<RestaurantTableEntity> lockActiveTables();
}
