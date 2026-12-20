package edu.rutmiit.reservation.grpcenrichment.config;

import edu.rutmiit.reservation.grpc.ReservationAnalyticsGrpc;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Конфигурация gRPC-клиента - создание канала и стаба.
 *
 * ManagedChannel - это соединение с gRPC-сервером. Для понимания можно считать,
 * что это похожая штука на HTTP-клиент для REST, только работает через HTTP/2.
 *
 * BlockingStub - синхронный клиентский объект. Мы вызываем метод analyzeReservation(),
 * поток ждёт ответ, а потом продолжает обработку сообщения RabbitMQ.
 */
@Configuration
public class GrpcClientConfig {

    private static final Logger log = LoggerFactory.getLogger(GrpcClientConfig.class);

    @Value("${grpc.client.analytics-server.host:localhost}")
    private String grpcHost;

    @Value("${grpc.client.analytics-server.port:9090}")
    private int grpcPort;

    private ManagedChannel channel;

    /**
     * Создаёт HTTP/2-канал к gRPC-серверу аналитики.
     *
     * usePlaintext() отключает TLS. Для учебного локального проекта это нормально,
     * потому что всё запускается на одной машине.
     */
    @Bean
    public ManagedChannel managedChannel(io.opentelemetry.api.OpenTelemetry telemetry) {
        channel = ManagedChannelBuilder
                .forAddress(grpcHost, grpcPort)
                .intercept(io.opentelemetry.instrumentation.grpc.v1_6.GrpcTelemetry.create(telemetry).newClientInterceptor(),
                        new RequestIdClientInterceptor())
                .usePlaintext()
                .build();

        log.info("gRPC channel created: {}:{}", grpcHost, grpcPort);
        return channel;
    }

    /**
     * BlockingStub генерируется из .proto-файла.
     * Через него Java-код вызывает метод ReservationAnalytics.AnalyzeReservation().
     */
    @Bean
    public ReservationAnalyticsGrpc.ReservationAnalyticsBlockingStub reservationAnalyticsStub(ManagedChannel channel) {
        return ReservationAnalyticsGrpc.newBlockingStub(channel);
    }

    /**
     * Корректно закрывает gRPC-канал при остановке приложения.
     */
    @PreDestroy
    public void shutdown() {
        if (channel != null && !channel.isShutdown()) {
            log.info("Closing gRPC channel...");
            channel.shutdown();
        }
    }
}
