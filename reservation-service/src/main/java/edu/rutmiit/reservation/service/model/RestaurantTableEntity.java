package edu.rutmiit.reservation.service.model;

import edu.rutmiit.reservation.apicontract.dto.HallType;
import edu.rutmiit.reservation.apicontract.dto.RestaurantTableResponse;
import jakarta.persistence.*;

@Entity
@Table(name = "restaurant_tables")
public class RestaurantTableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 20)
    private String number;

    @Enumerated(EnumType.STRING)
    @Column(name = "hall_type", nullable = false, length = 20)
    private HallType hallType;

    @Column(nullable = false)
    private int capacity;

    @Column(name = "near_window", nullable = false)
    private boolean nearWindow;

    @Column(nullable = false)
    private boolean active;

    protected RestaurantTableEntity() {
    }

    public Long getId() {
        return id;
    }

    public String getNumber() {
        return number;
    }

    public HallType getHallType() {
        return hallType;
    }

    public int getCapacity() {
        return capacity;
    }

    public boolean isNearWindow() {
        return nearWindow;
    }

    public boolean isActive() {
        return active;
    }

    public RestaurantTableResponse toResponse() {
        return RestaurantTableResponse.builder()
                .id(id)
                .number(number)
                .hallType(hallType)
                .capacity(capacity)
                .nearWindow(nearWindow)
                .active(active)
                .build();
    }
}
