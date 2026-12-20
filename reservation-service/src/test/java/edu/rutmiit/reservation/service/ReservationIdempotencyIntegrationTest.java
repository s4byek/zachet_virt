package edu.rutmiit.reservation.service;

import edu.rutmiit.reservation.apicontract.dto.*;
import edu.rutmiit.reservation.apicontract.exception.ReservationRuleViolationException;
import edu.rutmiit.reservation.service.event.ReservationEventPublisher;
import edu.rutmiit.reservation.service.service.IdempotentReservationService;
import edu.rutmiit.reservation.service.service.ReservationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {"management.server.port=0", "app.outbox.enabled=false",
        "spring.rabbitmq.listener.simple.auto-startup=false"})
@ActiveProfiles("session-auth")
@Testcontainers(disabledWithoutDocker = true)
@WithMockUser(username = "operator", roles = "OPERATOR")
class ReservationIdempotencyIntegrationTest {
    private static final java.util.concurrent.atomic.AtomicInteger nextDay = new java.util.concurrent.atomic.AtomicInteger(40);
    @Container
    static PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:17.6-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", database::getJdbcUrl);
        properties.add("spring.datasource.username", database::getUsername);
        properties.add("spring.datasource.password", database::getPassword);
    }

    @Autowired IdempotentReservationService service;
    @Autowired ReservationService reservations;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean ReservationEventPublisher events;

    @BeforeEach
    void resetEvents() {
        clearInvocations(events);
    }

    @Test
    void replayKeepsTheOriginalReservationTablePriceAndStatus() {
        UUID key = UUID.randomUUID();
        var request = request("Replay " + key);
        var first = service.create(key, request);
        assertThat(first.replayed()).isFalse();
        var repeat = service.create(key, withName(request, " " + request.guestName() + " "));
        assertThat(repeat.replayed()).isTrue();
        assertSameReservation(first.reservation(), repeat.reservation());
        reservations.pay(first.reservation().getId());
        assertSameReservation(first.reservation(), service.create(key, request).reservation());
        assertThat(countReservations(request.guestName())).isEqualTo(1);
        assertThat(countKeys(key)).isEqualTo(1);
        verify(events, times(1)).publishCreated(any());
    }

    @Test
    void changedPayloadAndChangedPreferencesAreRejected() {
        UUID key = UUID.randomUUID();
        var request = request("Mismatch " + key);
        service.create(key, request);
        expectStatus(() -> service.create(key, withName(request, "Different")), HttpStatus.UNPROCESSABLE_CONTENT);
        var anyTable = new ReservationRequest(request.guestName(), request.phone(), null, 2,
                request.startTime(), request.endTime(), request.hallType(), null);
        expectStatus(() -> service.create(key, anyTable), HttpStatus.UNPROCESSABLE_CONTENT);
        var anyHall = new ReservationRequest(request.guestName(), request.phone(), null, 2,
                request.startTime(), request.endTime(), null, request.nearWindow());
        expectStatus(() -> service.create(key, anyHall), HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(countReservations(request.guestName())).isEqualTo(1);
    }

    @Test
    void differentKeysAllowTwoIntentionalBookings() {
        var request = request("Two bookings " + UUID.randomUUID());
        var first = service.create(UUID.randomUUID(), request).reservation();
        var second = service.create(UUID.randomUUID(), request).reservation();
        assertThat(second.getId()).isNotEqualTo(first.getId());
        assertThat(second.getTable().getId()).isNotEqualTo(first.getTable().getId());
        assertThat(countReservations(request.guestName())).isEqualTo(2);
    }

    @Test
    void sameKeyFromAnotherUserDoesNotReturnTheFirstBooking() {
        UUID key = UUID.randomUUID();
        var request = request("Scoped " + key);
        var first = service.create(key, request).reservation();
        authenticate("alice", "ROLE_USER");
        var second = service.create(key, request).reservation();
        assertThat(second.getId()).isNotEqualTo(first.getId());
        assertThat(second.getDepositBreakdown()).isNull();
        assertThat(countKeys(key)).isEqualTo(2);
    }

    @Test
    void roleChangeCannotRevealSavedOperatorBreakdown() {
        UUID key = UUID.randomUUID();
        var request = request("Visibility " + key);
        assertThat(service.create(key, request).reservation().getDepositBreakdown()).isNotNull();
        authenticate("operator", "ROLE_USER");
        assertThat(service.create(key, request).reservation().getDepositBreakdown()).isNull();
    }

    @Test
    void expiredKeyIsRetainedAndRejected() {
        UUID key = UUID.randomUUID();
        var request = request("Expired " + key);
        service.create(key, request);
        jdbc.update("UPDATE reservation_idempotency SET expires_at = clock_timestamp() - interval '1 second' WHERE operation_key = ?", key);
        expectStatus(() -> service.create(key, request), HttpStatus.GONE);
        assertThat(countReservations(request.guestName())).isEqualTo(1);
        assertThat(countKeys(key)).isEqualTo(1);
    }

    @Test
    void businessFailureRollsBackTheKeyAndAllowsCorrectedRetry() {
        UUID key = UUID.randomUUID();
        var request = request("Invalid " + key);
        var invalid = new ReservationRequest(request.guestName(), request.phone(), null, 2,
                request.startTime(), request.endTime().plusDays(1), HallType.MAIN, false);
        assertThatThrownBy(() -> service.create(key, invalid)).isInstanceOf(ReservationRuleViolationException.class);
        assertThat(countKeys(key)).isZero();
        assertThat(countReservations(request.guestName())).isZero();
        assertThat(service.create(key, request).replayed()).isFalse();
    }

    @Test
    void outerRollbackRemovesBothTheBookingAndTheKey() {
        UUID key = UUID.randomUUID();
        var request = request("Rollback " + key);
        assertThatThrownBy(() -> new TransactionTemplate(transactions).execute(status -> {
            service.create(key, request);
            throw new IllegalStateException("Отказ до фиксации");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(countReservations(request.guestName())).isZero();
        assertThat(countKeys(key)).isZero();
        assertThat(service.create(key, request).replayed()).isFalse();
    }

    @Test
    void databaseFailureDoesNotLeaveAClaimedKey() {
        UUID key = UUID.randomUUID();
        assertThatThrownBy(() -> service.create(key, request("x".repeat(201))))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(countKeys(key)).isZero();
        assertThat(service.create(key, request("Corrected " + key)).replayed()).isFalse();
    }

    @Test
    void simultaneousDuplicatesCommitOneBooking() throws Exception {
        UUID key = UUID.randomUUID();
        var request = request("Concurrent " + key);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> { authenticate("operator", "ROLE_OPERATOR");
                try { start.await(); return service.create(key, request); }
                finally { SecurityContextHolder.clearContext(); } });
            var second = pool.submit(() -> { authenticate("operator", "ROLE_OPERATOR");
                try { start.await(); return service.create(key, request); }
                finally { SecurityContextHolder.clearContext(); } });
            start.countDown();
            var a = first.get(8, TimeUnit.SECONDS);
            var b = second.get(8, TimeUnit.SECONDS);
            assertSameReservation(a.reservation(), b.reservation());
            assertThat(a.replayed()).isNotEqualTo(b.replayed());
            assertThat(countReservations(request.guestName())).isEqualTo(1);
            assertThat(countKeys(key)).isEqualTo(1);
            verify(events, times(1)).publishCreated(any());
        }
    }

    @Test
    void waitingForAnUncommittedOwnerIsBounded() throws Exception {
        UUID key = UUID.randomUUID();
        var request = request("Lock " + key);
        var claimed = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var owner = pool.submit(() -> {
                authenticate("operator", "ROLE_OPERATOR");
                try {
                    return new TransactionTemplate(transactions).execute(status -> {
                        var result = service.create(key, request);
                        claimed.countDown();
                        try {
                            if (!release.await(8, TimeUnit.SECONDS)) throw new IllegalStateException("Не освобождён владелец");
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(e);
                        }
                        return result;
                    });
                } finally { SecurityContextHolder.clearContext(); }
            });
            try {
                assertThat(claimed.await(5, TimeUnit.SECONDS)).isTrue();
                expectStatus(() -> service.create(key, request), HttpStatus.CONFLICT);
            } finally { release.countDown(); }
            assertThat(owner.get(5, TimeUnit.SECONDS).replayed()).isFalse();
            assertThat(countKeys(key)).isEqualTo(1);
            assertThat(countReservations(request.guestName())).isEqualTo(1);
        }
    }

    private static void authenticate(String name, String role) {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(name, "unused",
                AuthorityUtils.createAuthorityList(role)));
        SecurityContextHolder.setContext(context);
    }

    private ReservationRequest request(String name) {
        LocalDateTime start = LocalDate.now().plusDays(nextDay.getAndIncrement()).atTime(18, 0);
        return new ReservationRequest(name, "+70000000000", null, 2, start, start.plusHours(1), HallType.MAIN, false);
    }

    private ReservationRequest withName(ReservationRequest request, String name) {
        return new ReservationRequest(name, request.phone(), request.email(), request.guestsCount(),
                request.startTime(), request.endTime(), request.hallType(), request.nearWindow());
    }

    private void assertSameReservation(ReservationResponse first, ReservationResponse second) {
        assertThat(second).usingRecursiveComparison().isEqualTo(first);
    }

    private void expectStatus(Runnable action, HttpStatus status) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
                failure -> assertThat(failure.getStatusCode()).isEqualTo(status));
    }

    private int countReservations(String name) {
        return jdbc.queryForObject("SELECT count(*) FROM reservations WHERE guest_name = ?", Integer.class, name);
    }

    private int countKeys(UUID key) {
        return jdbc.queryForObject("SELECT count(*) FROM reservation_idempotency WHERE operation_key = ?", Integer.class, key);
    }
}
