package edu.rutmiit.reservation.service.service;

import edu.rutmiit.reservation.apicontract.dto.ReservationRequest;
import edu.rutmiit.reservation.apicontract.dto.ReservationResponse;
import edu.rutmiit.reservation.service.config.ReservationAccess;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.UUID;

@Service
@PreAuthorize("hasAnyRole('USER', 'OPERATOR')")
public class IdempotentReservationService {
    private static final String OPERATION = "create-reservation-v1";
    private final JdbcTemplate jdbc;
    private final ReservationService reservations;
    private final ReservationAccess access;
    private final ReservationSnapshot snapshots;
    private final DepositVisibility visibility;
    private final JsonMapper json;

    public IdempotentReservationService(JdbcTemplate jdbc, ReservationService reservations, ReservationAccess access,
                                        ReservationSnapshot snapshots, DepositVisibility visibility, JsonMapper json) {
        this.jdbc = jdbc;
        this.reservations = reservations;
        this.access = access;
        this.snapshots = snapshots;
        this.visibility = visibility;
        this.json = json;
    }

    public record Result(ReservationResponse reservation, boolean replayed) {}
    private record Stored(String fingerprint, String state, String response, boolean expired) {}

    @Transactional(isolation = Isolation.READ_COMMITTED, timeout = 3)
    public Result create(UUID key, ReservationRequest request) {
        long principal = access.currentUser().getId();
        jdbc.execute("SET LOCAL lock_timeout = '1000ms'");
        jdbc.execute("SET LOCAL statement_timeout = '2000ms'");
        ReservationRequest canonical = canonical(request);
        String fingerprint = fingerprint(canonical);
        int claimed;
        try {
            claimed = jdbc.update("""
                    INSERT INTO reservation_idempotency
                        (principal_id, operation, operation_key, request_fingerprint, state)
                    VALUES (?, ?, ?, ?, 'IN_PROGRESS') ON CONFLICT DO NOTHING
                    """, principal, OPERATION, key, fingerprint);
        } catch (DataAccessException failure) {
            if (failure.getMostSpecificCause() instanceof SQLException sql && "55P03".equals(sql.getSQLState())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Запрос с этим ключом ещё выполняется; повторите тот же ключ позже");
            }
            throw failure;
        }
        if (claimed == 0) {
            // Отдельный SELECT в READ COMMITTED видит уже зафиксированный результат победителя.
            Stored stored = jdbc.queryForObject("""
                    SELECT request_fingerprint, state, response_body,
                           expires_at <= clock_timestamp() AS expired
                    FROM reservation_idempotency
                    WHERE principal_id = ? AND operation = ? AND operation_key = ?
                    """, (row, index) -> new Stored(row.getString("request_fingerprint"), row.getString("state"),
                    row.getString("response_body"), row.getBoolean("expired")), principal, OPERATION, key);
            if (stored == null) throw new IllegalStateException("Не найден результат бронирования");
            if (stored.expired()) throw new ResponseStatusException(HttpStatus.GONE,
                    "Срок ключа истёк; проверьте созданные брони перед новым запросом");
            if (!stored.fingerprint().equals(fingerprint)) throw new ResponseStatusException(
                    HttpStatus.UNPROCESSABLE_CONTENT, "Ключ уже использован с другими параметрами бронирования");
            if (!stored.state().equals("COMPLETED")) throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Запрос с этим ключом ещё выполняется");
            return new Result(visibility.forReservation(snapshots.read(stored.response())), true);
        }

        ReservationResponse created = reservations.create(canonical);
        int completed = jdbc.update("""
                UPDATE reservation_idempotency SET state = 'COMPLETED', reservation_id = ?, response_body = ?::jsonb
                WHERE principal_id = ? AND operation = ? AND operation_key = ?
                """, created.getId(), snapshots.write(created), principal, OPERATION, key);
        if (completed != 1) throw new IllegalStateException("Не удалось сохранить результат бронирования");
        return new Result(created, false);
    }

    static ReservationRequest canonical(ReservationRequest request) {
        String email = request.email() == null || request.email().isBlank() ? null : request.email().trim();
        return new ReservationRequest(request.guestName().trim(), request.phone().trim(), email, request.guestsCount(),
                request.startTime(), request.endTime(), request.hallType(), request.nearWindow());
    }

    private String fingerprint(ReservationRequest canonical) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(json.writeValueAsBytes(canonical)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 недоступен", impossible);
        }
    }
}
