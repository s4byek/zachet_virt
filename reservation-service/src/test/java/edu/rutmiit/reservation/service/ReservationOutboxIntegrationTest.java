package edu.rutmiit.reservation.service;

import edu.rutmiit.reservation.apicontract.dto.HallType;
import edu.rutmiit.reservation.apicontract.dto.ReservationRequest;
import edu.rutmiit.reservation.events.RoutingKeys;
import edu.rutmiit.reservation.service.event.OutboxRelay;
import edu.rutmiit.reservation.service.service.IdempotentReservationService;
import edu.rutmiit.reservation.service.service.ReservationService;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {"management.server.port=0", "app.outbox.enabled=false"})
@ActiveProfiles("session-auth")
@Testcontainers(disabledWithoutDocker = true)
@WithMockUser(username = "operator", roles = "OPERATOR")
class ReservationOutboxIntegrationTest {
    @Container static final PostgreSQLContainer database = new PostgreSQLContainer("postgres:17.6-alpine");
    @Container static final RabbitMQContainer broker = new RabbitMQContainer("rabbitmq:4.1.8-management-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", database::getJdbcUrl);
        registry.add("spring.datasource.username", database::getUsername);
        registry.add("spring.datasource.password", database::getPassword);
        registry.add("spring.rabbitmq.host", broker::getHost);
        registry.add("spring.rabbitmq.port", () -> broker.getMappedPort(5672));
        registry.add("spring.rabbitmq.username", () -> "guest");
        registry.add("spring.rabbitmq.password", () -> "guest");
    }

    @Autowired ReservationService reservations;
    @Autowired IdempotentReservationService idempotentReservations;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired RabbitAdmin rabbitAdmin;
    @Autowired RabbitTemplate rabbit;
    @Autowired TopicExchange eventsExchange;
    @Autowired OutboxRelay relay;
    @Autowired JsonMapper json;

    @Test
    void rollbackRemovesTheBookingAndItsOutboxEvent() {
        long reservationId = new TransactionTemplate(transactions).execute(transaction -> {
            long id = reservations.create(request("Rollback " + UUID.randomUUID())).getId();
            assertThat(outboxCount(id)).isOne();
            transaction.setRollbackOnly();
            return id;
        });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservations WHERE id = ?", Long.class, reservationId))
                .isZero();
        assertThat(outboxCount(reservationId)).isZero();
    }

    @Test
    void returnedMessageStaysPendingAndRetryPublishesTheSameEvent() {
        rabbitAdmin.initialize();
        var binding = BindingBuilder.bind(new Queue(RoutingKeys.AUDIT_QUEUE)).to(eventsExchange).with(RoutingKeys.ALL_EVENTS);
        rabbitAdmin.removeBinding(binding);
        UUID eventId;
        String payload;
        try {
            var request = request("Delivery " + UUID.randomUUID());
            UUID key = UUID.randomUUID();
            long id = idempotentReservations.create(key, request).reservation().getId();
            assertThat(idempotentReservations.create(key, request).replayed()).isTrue();
            assertThat(outboxCount(id)).isOne();
            eventId = jdbc.queryForObject("SELECT event_id FROM outbox_events WHERE reservation_id = ?", UUID.class, id);
            payload = jdbc.queryForObject("SELECT payload FROM outbox_events WHERE event_id = ?", String.class, eventId);
            relay.publishBatch();
            assertThat(jdbc.queryForObject("""
                    SELECT published_at IS NULL AND attempt_count = 1 AND next_attempt_at > occurred_at
                    FROM outbox_events WHERE event_id = ?
                    """, Boolean.class, eventId)).isTrue();
        } finally {
            rabbitAdmin.declareBinding(binding);
        }

        jdbc.update("UPDATE outbox_events SET next_attempt_at = clock_timestamp() WHERE event_id = ?", eventId);
        relay.publishBatch();
        var delivered = rabbit.receive(RoutingKeys.AUDIT_QUEUE, 5000);
        assertThat(delivered).isNotNull();
        assertThat(delivered.getMessageProperties().getReceivedDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
        assertThat(delivered.getMessageProperties().getMessageId()).isEqualTo(eventId.toString());
        var publishedBody = json.readTree(delivered.getBody());
        assertThat(publishedBody).isEqualTo(json.readTree(payload));
        assertThat(publishedBody.at("/metadata/eventId").asText()).isEqualTo(eventId.toString());
        assertThat(delivered.getMessageProperties().getHeader("X-Request-ID").toString())
                .isEqualTo(publishedBody.at("/metadata/requestId").asText());
        assertThat(jdbc.queryForObject("""
                SELECT published_at IS NOT NULL AND attempt_count = 2 FROM outbox_events WHERE event_id = ?
                """, Boolean.class, eventId)).isTrue();
    }

    private long outboxCount(long reservationId) {
        return jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE reservation_id = ?", Long.class, reservationId);
    }

    private ReservationRequest request(String guestName) {
        var start = LocalDate.now().plusDays(65).atTime(18, 0);
        return new ReservationRequest(guestName, "+70000000000", null, 2, start, start.plusHours(1), HallType.MAIN, false);
    }
}
