package edu.rutmiit.reservation.auditservice.storage;

import edu.rutmiit.reservation.auditservice.model.AuditEntry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

@Component
public class AuditStorage {

    private static final String COLUMNS = "sequence_number, event_id, event_type, source, "
            + "event_timestamp, received_at, description";

    private final JdbcTemplate jdbc;
    private final RowMapper<AuditEntry> rowMapper = this::mapEntry;

    public AuditStorage(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public AuditEntry save(AuditEntry entry) {
        var receivedAt = OffsetDateTime.ofInstant(entry.receivedAt(), ZoneOffset.UTC);
        int claimed = jdbc.update("""
                INSERT INTO processed_messages (event_id, processed_at)
                VALUES (?, ?) ON CONFLICT (event_id) DO NOTHING
                """, entry.eventId(), receivedAt);
        if (claimed == 0) return null;

        String sql = "INSERT INTO audit_entries (event_id, event_type, source, event_timestamp, received_at, description) "
                + "VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (event_id) DO NOTHING RETURNING " + COLUMNS;
        List<AuditEntry> inserted = jdbc.query(sql, rowMapper,
                entry.eventId(), entry.eventType(), entry.source(),
                OffsetDateTime.ofInstant(entry.eventTimestamp(), ZoneOffset.UTC),
                receivedAt, entry.description());
        return inserted.isEmpty() ? null : inserted.getFirst();
    }

    public List<AuditEntry> findLatest(int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM audit_entries ORDER BY sequence_number DESC LIMIT ?",
                rowMapper, Math.max(0, Math.min(limit, 1000)));
    }

    public int count() {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM audit_entries", Integer.class);
        return count == null ? 0 : count;
    }

    private AuditEntry mapEntry(ResultSet rs, int rowNumber) throws SQLException {
        return new AuditEntry(
                rs.getLong("sequence_number"),
                rs.getString("event_id"),
                rs.getString("event_type"),
                rs.getString("source"),
                rs.getObject("event_timestamp", OffsetDateTime.class).toInstant(),
                rs.getObject("received_at", OffsetDateTime.class).toInstant(),
                rs.getString("description")
        );
    }
}
