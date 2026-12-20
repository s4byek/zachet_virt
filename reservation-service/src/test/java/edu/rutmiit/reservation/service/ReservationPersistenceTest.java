package edu.rutmiit.reservation.service;

import edu.rutmiit.reservation.apicontract.dto.*;
import edu.rutmiit.reservation.apicontract.exception.ReservationRuleViolationException;
import edu.rutmiit.reservation.service.event.ReservationEventPublisher;
import edu.rutmiit.reservation.service.service.ReservationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "app.outbox.enabled=false")
@org.springframework.test.context.ActiveProfiles("session-auth")
@Testcontainers(disabledWithoutDocker = true)
@WithMockUser(username = "operator", roles = "OPERATOR")
class ReservationPersistenceTest {

    @Container
    static PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:17.6-alpine")
            .withDatabaseName("restaurant_reservations");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", database::getJdbcUrl);
        properties.add("spring.datasource.username", database::getUsername);
        properties.add("spring.datasource.password", database::getPassword);
    }

    @Autowired
    ReservationService reservations;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    ReservationEventPublisher eventPublisher;

    @Test
    void flywayKeepsTheRestaurantAndDemoReservations() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM restaurant_tables", Integer.class)).isEqualTo(16);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservations", Integer.class)).isGreaterThanOrEqualTo(2);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success", Integer.class)).isEqualTo(8);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservations WHERE owner_id IS NULL", Integer.class))
                .isZero();
        assertThat(reservations.findById(1L).getTable().getNumber()).isEqualTo("M-01");
    }

    @Test
    void depositExplanationUsesTheSavedAmounts() {
        jdbc.update("""
                UPDATE reservations
                SET deposit_amount = 1200, base_deposit = 1200,
                    raw_amount = 1200, rounded_amount = 1200
                WHERE id = 1
                """);

        ReservationResponse saved = reservations.findById(1L);
        assertThat(saved.getDepositAmount()).isEqualTo(1200);
        assertThat(saved.getDepositBreakdown().getBaseDeposit()).isEqualTo(1200);
        assertThat(saved.getDepositBreakdown().getExplanation()).contains("1200").doesNotContain("1000");
    }

    @Test
    void concurrentRequestsChooseDifferentTables() throws Exception {
        LocalDateTime start = LocalDate.now().plusDays(10).atTime(18, 0);
        CountDownLatch startTogether = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        SecurityContext securityContext = SecurityContextHolder.getContext();
        try {
            Future<ReservationResponse> first = workers.submit(() -> {
                SecurityContextHolder.setContext(securityContext);
                try {
                    startTogether.await();
                    return reservations.create(request("First Guest", start));
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });
            Future<ReservationResponse> second = workers.submit(() -> {
                SecurityContextHolder.setContext(securityContext);
                try {
                    startTogether.await();
                    return reservations.create(request("Second Guest", start));
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });
            startTogether.countDown();

            ReservationResponse firstResult = first.get();
            ReservationResponse secondResult = second.get();
            assertThat(firstResult.getTable().getId()).isNotEqualTo(secondResult.getTable().getId());
            assertThat(firstResult.getTable().getCapacity()).isEqualTo(2);
            assertThat(secondResult.getTable().getCapacity()).isEqualTo(2);
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void databaseRejectsOverlappingReservationsEvenOutsideTheService() {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO reservations (
                    table_id, owner_id, guest_name, phone, email, guests_count, start_time, end_time,
                    status, deposit_amount, base_deposit, day_multiplier, occupancy_multiplier,
                    duration_multiplier, placement_multiplier, guest_multiplier, final_multiplier,
                    occupied_tables, total_tables, occupancy_percent, raw_amount, rounded_amount,
                    created_at, updated_at
                )
                SELECT table_id, owner_id, guest_name, phone, email, guests_count, start_time, end_time,
                    status, deposit_amount, base_deposit, day_multiplier, occupancy_multiplier,
                    duration_multiplier, placement_multiplier, guest_multiplier, final_multiplier,
                    occupied_tables, total_tables, occupancy_percent, raw_amount, rounded_amount,
                    created_at, updated_at
                FROM reservations WHERE id = 1
                """))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void paidReservationCannotBeEditedAndCanStillBeCancelled() {
        LocalDateTime start = LocalDate.now().plusDays(11).atTime(18, 0);
        ReservationResponse created = reservations.create(request("Paid Guest", start));
        ReservationResponse paid = reservations.pay(created.getId());

        assertThat(paid.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(reservations.pay(created.getId()).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThatThrownBy(() -> reservations.update(created.getId(), new UpdateReservationRequest(
                "Paid Guest", "+70000000000", null, 2, start, start.plusHours(1), HallType.MAIN, false)))
                .isInstanceOf(ReservationRuleViolationException.class);
        assertThat(reservations.cancel(created.getId()).getStatus()).isEqualTo(ReservationStatus.CANCELLED);
    }

    @Test
    void databaseRejectsReservationsAcrossCalendarDays() {
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE reservations SET end_time = start_time + interval '1 day' WHERE id = 1"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("reservation_same_day");
    }

    private ReservationRequest request(String name, LocalDateTime start) {
        return new ReservationRequest(name, "+70000000000", null, 2,
                start, start.plusHours(1), HallType.MAIN, false);
    }
}
