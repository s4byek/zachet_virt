package edu.rutmiit.reservation.grpcanalytics.config;

import edu.rutmiit.reservation.grpcanalytics.service.ReservationAnalyticsServiceImpl;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Starts and stops the standalone gRPC server.
 *
 * This class mirrors GrpcServerLifecycle from the reference project.
 */
@Component
public class GrpcServerLifecycle implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(GrpcServerLifecycle.class);

    @Value("${grpc.server.port:9090}")
    private int grpcPort;

    private final io.opentelemetry.api.OpenTelemetry telemetry;

    public GrpcServerLifecycle(io.opentelemetry.api.OpenTelemetry telemetry) {
        this.telemetry = telemetry;
    }

    private Server server;
    private boolean running = false;

    @Override
    public void start() {
        try {
            server = ServerBuilder.forPort(grpcPort)
                    .addService(new ReservationAnalyticsServiceImpl())
                    .intercept(new RequestIdServerInterceptor())
                    .intercept(io.opentelemetry.instrumentation.grpc.v1_6.GrpcTelemetry.create(telemetry).newServerInterceptor())
                    .build()
                    .start();

            running = true;
            log.info("gRPC reservation analytics server started on port {}", grpcPort);
            log.info("Service: ReservationAnalytics.AnalyzeReservation()");
        } catch (IOException e) {
            throw new RuntimeException("Failed to start gRPC server on port " + grpcPort, e);
        }
    }

    @Override
    public void stop() {
        if (server != null) {
            log.info("Stopping gRPC reservation analytics server...");
            server.shutdown();
            running = false;
            log.info("gRPC reservation analytics server stopped");
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return Integer.MAX_VALUE;
    }
}
