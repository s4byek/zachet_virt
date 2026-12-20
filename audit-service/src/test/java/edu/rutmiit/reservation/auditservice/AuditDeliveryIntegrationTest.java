package edu.rutmiit.reservation.auditservice;

import edu.rutmiit.reservation.auditservice.listener.AuditEventListener;
import edu.rutmiit.reservation.events.EventEnvelope;
import edu.rutmiit.reservation.events.EventMetadata;
import edu.rutmiit.reservation.events.ReservationEvent;
import edu.rutmiit.reservation.events.RoutingKeys;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.LocalDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "management.server.port=0")
@Testcontainers(disabledWithoutDocker = true)
class AuditDeliveryIntegrationTest {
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

    @Autowired AuditEventListener listener;
    @Autowired JdbcTemplate jdbc;
    @Autowired RabbitTemplate rabbit;
    @Autowired JsonMapper json;
    @Autowired MeterRegistry meters;

    @Test
    void duplicateBrokerDeliveriesAndUnknownFieldsLeaveOneAuditEntry() throws Exception {
        var event = created();
        String id = event.metadata().eventId();
        ObjectNode extended = json.valueToTree(event);
        ((ObjectNode) extended.get("payload")).put("specialOffer", "optional");
        // Такой конверт мог остаться в очереди после обновления приложений.
        ((ObjectNode) extended.get("metadata")).remove("eventVersion");
        var delivery = message(extended);
        var duplicates = meters.counter("restaurant.audit.events", "result", "duplicate");
        double before = duplicates.count();
        for (int i = 0; i < 3; i++) rabbit.send(RoutingKeys.EXCHANGE, RoutingKeys.RESERVATION_CREATED, delivery);
        await(() -> duplicates.count() == before + 2);
        assertOneEffect(id);
    }

    @Test
    void simultaneousDeliveriesClaimTheSameEventOnlyOnce() throws Exception {
        var event = created();
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> {
                start.await();
                listener.handleEvent(message(event));
                return true;
            });
            var second = workers.submit(() -> {
                start.await();
                listener.handleEvent(message(event));
                return true;
            });
            start.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }
        assertOneEffect(event.metadata().eventId());
    }

    @Test
    void auditInsertFailureRollsBackTheInboxClaim() {
        var event = created();
        String id = event.metadata().eventId();
        var invalid = new EventEnvelope<>(new EventMetadata(id, event.metadata().timestamp(), "x".repeat(101),
                RoutingKeys.RESERVATION_CREATED), event.payload());
        assertThatThrownBy(() -> listener.handleEvent(message(invalid))).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_messages WHERE event_id = ?", Long.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_entries WHERE event_id = ?", Long.class, id)).isZero();

        listener.handleEvent(message(event));
        assertOneEffect(id);
    }

    @Test
    void invalidMessageGoesToDlqAfterThreeAttempts() {
        var event = created();
        var broken = message(new EventEnvelope<>(event.metadata(), null));
        var attempts = meters.counter("restaurant.audit.delivery.attempts");
        double before = attempts.count();
        rabbit.send(RoutingKeys.EXCHANGE, RoutingKeys.RESERVATION_CREATED, broken);
        var dead = rabbit.receive(RoutingKeys.AUDIT_DLQ, 15000);
        assertThat(dead).isNotNull();
        assertThat(dead.getBody()).isEqualTo(broken.getBody());
        assertThat(attempts.count()).isEqualTo(before + 3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_messages WHERE event_id = ?", Long.class,
                event.metadata().eventId())).isZero();
    }

    private EventEnvelope<ReservationEvent.Created> created() {
        var start = LocalDateTime.of(2026, 12, 21, 18, 0);
        return EventEnvelope.wrap(new ReservationEvent.Created(12L, 1L, "M-01", "Demo", "+70000000000", null,
                2, start, start.plusHours(1), 1000, "MAIN", false, 0.1), "reservation-service", RoutingKeys.RESERVATION_CREATED);
    }

    private Message message(Object event) {
        var properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        return new Message(json.writeValueAsBytes(event), properties);
    }

    private void assertOneEffect(String id) {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_messages WHERE event_id = ?", Long.class, id)).isOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_entries WHERE event_id = ?", Long.class, id)).isOne();
    }

    private void await(BooleanSupplier done) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (!done.getAsBoolean() && System.nanoTime() < end) Thread.sleep(100);
        assertThat(done.getAsBoolean()).isTrue();
    }
}
