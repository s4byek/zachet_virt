package edu.rutmiit.reservation.grpcanalytics;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * gRPC analytics server for restaurant reservations.
 *
 * Starts a Spring Boot application for HTTP health endpoints and a separate gRPC server on port 9090.
 */
@SpringBootApplication
public class GrpcReservationAnalyticsServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(GrpcReservationAnalyticsServerApplication.class, args);
    }
}
