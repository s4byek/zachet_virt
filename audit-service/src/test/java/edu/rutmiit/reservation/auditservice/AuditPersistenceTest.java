package edu.rutmiit.reservation.auditservice;

import edu.rutmiit.reservation.auditservice.model.AuditEntry;
import edu.rutmiit.reservation.auditservice.storage.AuditStorage;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class AuditPersistenceTest {

    @Container
    static PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:17.6-alpine")
            .withDatabaseName("restaurant_audit");

    static JdbcTemplate jdbc;

    @BeforeAll
    static void migrate() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                database.getJdbcUrl(), database.getUsername(), database.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        jdbc = new JdbcTemplate(dataSource);
    }

    @Test
    void entriesSurviveAStorageRestartAndDuplicateEventsAreIgnored() {
        AuditEntry event = new AuditEntry(0, "test-event-1", "reservation.created", "reservation-service",
                Instant.now(), Instant.now(), "Test reservation");

        AuditStorage firstInstance = new AuditStorage(jdbc);
        assertThat(firstInstance.save(event)).isNotNull();
        assertThat(firstInstance.save(event)).isNull();

        AuditStorage restartedInstance = new AuditStorage(jdbc);
        assertThat(restartedInstance.count()).isEqualTo(1);
        assertThat(restartedInstance.findLatest(10)).singleElement()
                .extracting(AuditEntry::eventId).isEqualTo("test-event-1");
    }
}
