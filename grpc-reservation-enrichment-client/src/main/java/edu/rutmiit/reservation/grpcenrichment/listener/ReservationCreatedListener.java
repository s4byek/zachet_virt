package edu.rutmiit.reservation.grpcenrichment.listener;

import edu.rutmiit.reservation.events.EventMetadata;
import edu.rutmiit.reservation.events.ReservationEvent;
import edu.rutmiit.reservation.grpc.AnalyzeReservationRequest;
import edu.rutmiit.reservation.grpc.ReservationAnalysisResponse;
import edu.rutmiit.reservation.grpc.ReservationAnalyticsGrpc;
import edu.rutmiit.reservation.grpcenrichment.config.RabbitMQConfig;
import edu.rutmiit.reservation.grpcenrichment.publisher.EnrichmentEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Слушатель событий reservation.created из RabbitMQ.
 *
 * Здесь находится основной сценарий enrichment-клиента:
 * 1. получить JSON-сообщение из очереди;
 * 2. достать из envelope полезную нагрузку ReservationEvent.Created;
 * 3. собрать gRPC-запрос;
 * 4. вызвать gRPC-сервер аналитики;
 * 5. отправить результат как новое событие reservation.enriched.
 */
@Component
public class ReservationCreatedListener {

    private static final Logger log = LoggerFactory.getLogger(ReservationCreatedListener.class);

    private final ReservationAnalyticsGrpc.ReservationAnalyticsBlockingStub analyticsStub;
    private final EnrichmentEventPublisher enrichmentPublisher;
    private final JsonMapper jsonMapper;

    public ReservationCreatedListener(ReservationAnalyticsGrpc.ReservationAnalyticsBlockingStub analyticsStub,
                                      EnrichmentEventPublisher enrichmentPublisher,
                                      JsonMapper jsonMapper) {
        this.analyticsStub = analyticsStub;
        this.enrichmentPublisher = enrichmentPublisher;
        this.jsonMapper = jsonMapper;
    }

    /**
     * Обрабатывает событие reservation.created.
     *
     * messageConverter = "" оставлен как в примере: мы вручную читаем тело сообщения,
     * потому что envelope содержит generic payload, и так проще контролировать тип.
     */
    @RabbitListener(queues = RabbitMQConfig.ENRICHMENT_QUEUE, messageConverter = "")
    public void handleReservationCreated(Message message) {
        try {
            byte[] body = message.getBody();
            JsonNode root = jsonMapper.readTree(body);

            JsonNode metaNode = root.get("metadata");
            EventMetadata metadata = jsonMapper.treeToValue(metaNode, EventMetadata.class);

            JsonNode payloadNode = root.get("payload");
            ReservationEvent.Created reservationCreated =
                    jsonMapper.treeToValue(payloadNode, ReservationEvent.Created.class);

            log.info("Reservation created event received: reservationId={}, table={}, guests={} [eventId={}]",
                    reservationCreated.reservationId(),
                    reservationCreated.tableNumber(),
                    reservationCreated.guestsCount(),
                    metadata.eventId());

            AnalyzeReservationRequest grpcRequest = AnalyzeReservationRequest.newBuilder()
                    .setReservationId(reservationCreated.reservationId())
                    .setTableId(reservationCreated.tableId())
                    .setTableNumber(reservationCreated.tableNumber() != null ? reservationCreated.tableNumber() : "")
                    .setHallType(reservationCreated.hallType() != null ? reservationCreated.hallType() : "")
                    .setGuestsCount(reservationCreated.guestsCount())
                    .setStartTime(reservationCreated.startTime() != null ? reservationCreated.startTime().toString() : "")
                    .setEndTime(reservationCreated.endTime() != null ? reservationCreated.endTime().toString() : "")
                    .setDepositAmount(reservationCreated.depositAmount())
                    .setOccupancyPercent(reservationCreated.occupancyPercent())
                    .setNearWindow(reservationCreated.nearWindow())
                    .build();

            log.info("Calling gRPC: ReservationAnalytics.AnalyzeReservation(reservationId={})",
                    reservationCreated.reservationId());
            ReservationAnalysisResponse grpcResponse = analyticsStub.withDeadlineAfter(2, java.util.concurrent.TimeUnit.SECONDS).analyzeReservation(grpcRequest);

            log.info("gRPC response received: reservationId={}, load={}, deposit={}, duration={}, priority={}",
                    grpcResponse.getReservationId(),
                    grpcResponse.getLoadLevel(),
                    grpcResponse.getDepositCategory(),
                    grpcResponse.getDurationCategory(),
                    grpcResponse.getPriorityScore());

            ReservationEvent.Enriched enrichedEvent = new ReservationEvent.Enriched(
                    grpcResponse.getReservationId(),
                    grpcResponse.getLoadLevel(),
                    grpcResponse.getDepositCategory(),
                    grpcResponse.getDurationCategory(),
                    grpcResponse.getPriorityScore(),
                    grpcResponse.getRecommendation()
            );

            enrichmentPublisher.publishEnriched(enrichedEvent);

            log.info("Reservation enriched: reservationId={}, reservation.enriched sent",
                    reservationCreated.reservationId());

        } catch (io.grpc.StatusRuntimeException e) {
            log.error("gRPC error while enriching reservation: {} ({})",
                    e.getStatus().getDescription(), e.getStatus().getCode());
            throw new RuntimeException("gRPC call failed", e);

        } catch (Exception e) {
            log.error("Failed to handle reservation.created event: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to handle reservation.created event", e);
        }
    }
}
