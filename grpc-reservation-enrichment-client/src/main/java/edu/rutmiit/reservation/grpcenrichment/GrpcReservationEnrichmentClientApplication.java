package edu.rutmiit.reservation.grpcenrichment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * gRPC Enrichment Client - микросервис обогащения бронирований.
 *
 * Слушает событие reservation.created из RabbitMQ, вызывает gRPC-сервер аналитики
 * и публикует reservation.enriched обратно в RabbitMQ.
 *
 * Запуск:
 *   mvnw spring-boot:run -pl grpc-reservation-enrichment-client
 */
@SpringBootApplication
public class GrpcReservationEnrichmentClientApplication {

    public static void main(String[] args) {
        SpringApplication.run(GrpcReservationEnrichmentClientApplication.class, args);
    }
}
