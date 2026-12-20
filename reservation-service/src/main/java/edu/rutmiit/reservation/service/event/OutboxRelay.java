package edu.rutmiit.reservation.service.event;

import edu.rutmiit.reservation.events.RoutingKeys;
import edu.rutmiit.reservation.service.config.RequestIds;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

@Component
public class OutboxRelay {
    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int BATCH_SIZE = 50;
    private final OutboxStore outbox;
    private final RabbitTemplate rabbit;
    private final ObservationRegistry observations;
    private final Counter confirmed;
    private final Counter retried;
    private final AtomicReference<OutboxStore.Backlog> backlog = new AtomicReference<>();

    public OutboxRelay(OutboxStore outbox, RabbitTemplate rabbit, ObservationRegistry observations, MeterRegistry meters) {
        this.outbox = outbox;
        this.rabbit = rabbit;
        this.observations = observations;
        confirmed = meters.counter("restaurant.outbox.publications", "result", "confirmed");
        retried = meters.counter("restaurant.outbox.publications", "result", "retry");
        Gauge.builder("restaurant.outbox.pending", backlog, value -> {
            var current = value.get();
            return current == null ? Double.NaN : current.count();
        }).register(meters);
        Gauge.builder("restaurant.outbox.oldest.age", backlog, value -> {
            var current = value.get();
            if (current == null) return Double.NaN;
            return current.oldest() == null ? 0
                    : Math.max(0, Duration.between(current.oldest(), Instant.now()).toMillis() / 1000.0);
        }).baseUnit("seconds").register(meters);
    }

    @Scheduled(fixedDelayString = "${app.outbox.fixed-delay:1000}")
    public void publishBatch() {
        for (int i = 0; i < BATCH_SIZE && !Thread.currentThread().isInterrupted(); i++) {
            var event = outbox.claim();
            if (event == null) break;
            try (var requestId = MDC.putCloseable("requestId", event.requestId())) {
                boolean published = Observation.createNotStarted("restaurant.outbox.publish", observations)
                        .observe(() -> publish(event));
                if (!published) break;
            }
        }
        backlog.set(outbox.backlog());
    }

    private boolean publish(OutboxStore.PendingEvent event) {
        var properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setContentEncoding(StandardCharsets.UTF_8.name());
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        properties.setMessageId(event.id().toString());
        properties.setHeader(RequestIds.HEADER, event.requestId());
        var message = new Message(event.payload().getBytes(StandardCharsets.UTF_8), properties);
        var correlation = new CorrelationData(event.id() + ":" + event.attemptCount());
        try {
            rabbit.send(RoutingKeys.EXCHANGE, event.routingKey(), message, correlation);
            var confirm = correlation.getFuture().get(5, TimeUnit.SECONDS);
            if (correlation.getReturned() != null) return retry(event, "unroutable");
            if (!confirm.ack()) return retry(event, "nack");
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return false;
        } catch (AmqpException | ExecutionException | TimeoutException failure) {
            return retry(event, failure.getClass().getSimpleName());
        }
        if (outbox.markPublished(event)) {
            confirmed.increment();
            log.atInfo().addKeyValue("event", "outbox.published").addKeyValue("eventId", event.id())
                    .addKeyValue("attempt", event.attemptCount()).log("RabbitMQ подтвердил публикацию");
        }
        return true;
    }

    private boolean retry(OutboxStore.PendingEvent event, String reason) {
        long seconds = Math.min(30, 1L << Math.min(event.attemptCount() - 1, 5));
        outbox.retryLater(event, seconds);
        retried.increment();
        log.atWarn().addKeyValue("event", "outbox.retry").addKeyValue("eventId", event.id())
                .addKeyValue("reason", reason).addKeyValue("nextDelaySeconds", seconds)
                .log("Публикация будет повторена");
        return false;
    }
}
