package edu.rutmiit.reservation.grpcanalytics.service;

import edu.rutmiit.reservation.grpc.AnalyzeReservationRequest;
import edu.rutmiit.reservation.grpc.ReservationAnalysisResponse;
import edu.rutmiit.reservation.grpc.ReservationAnalyticsGrpc;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * gRPC implementation of reservation analytics.
 *
 * It does not create or update reservations. It only calculates an analytical summary:
 * load level, deposit category, duration category, priority score and recommendation.
 */
public class ReservationAnalyticsServiceImpl extends ReservationAnalyticsGrpc.ReservationAnalyticsImplBase {

    private static final Logger log = LoggerFactory.getLogger(ReservationAnalyticsServiceImpl.class);

    @Override
    public void analyzeReservation(AnalyzeReservationRequest request,
                                   StreamObserver<ReservationAnalysisResponse> responseObserver) {
        log.info("gRPC request: analyze reservation id={}, table={}, guests={}, deposit={}",
                request.getReservationId(), request.getTableNumber(), request.getGuestsCount(), request.getDepositAmount());

        String loadLevel = classifyLoad(request.getOccupancyPercent());
        String depositCategory = classifyDeposit(request.getDepositAmount(), request.getHallType());
        String durationCategory = classifyDuration(request.getStartTime(), request.getEndTime());
        double priorityScore = calculatePriorityScore(request, loadLevel, depositCategory, durationCategory);
        String recommendation = buildRecommendation(request, loadLevel, depositCategory, durationCategory, priorityScore);

        ReservationAnalysisResponse response = ReservationAnalysisResponse.newBuilder()
                .setReservationId(request.getReservationId())
                .setLoadLevel(loadLevel)
                .setDepositCategory(depositCategory)
                .setDurationCategory(durationCategory)
                .setPriorityScore(priorityScore)
                .setRecommendation(recommendation)
                .build();

        log.info("gRPC response: reservation id={}, load={}, deposit={}, duration={}, priority={}",
                response.getReservationId(), loadLevel, depositCategory, durationCategory, priorityScore);

        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }

    private String classifyLoad(double occupancyPercent) {
        if (occupancyPercent >= 90.0) {
            return "CRITICAL";
        }
        if (occupancyPercent >= 70.0) {
            return "HIGH";
        }
        if (occupancyPercent >= 50.0) {
            return "NORMAL";
        }
        return "LOW";
    }

    private String classifyDeposit(int depositAmount, String hallType) {
        if ("VIP".equalsIgnoreCase(hallType) || depositAmount >= 15000) {
            return "VIP";
        }
        if (depositAmount >= 7000) {
            return "HIGH";
        }
        if (depositAmount >= 3000) {
            return "MEDIUM";
        }
        return "LOW";
    }

    private String classifyDuration(String startTime, String endTime) {
        long minutes = durationMinutes(startTime, endTime);
        if (minutes <= 60) {
            return "SHORT";
        }
        if (minutes <= 120) {
            return "NORMAL";
        }
        return "LONG";
    }

    private double calculatePriorityScore(AnalyzeReservationRequest request, String loadLevel,
                                          String depositCategory, String durationCategory) {
        double score = 3.0;

        score += switch (depositCategory) {
            case "VIP" -> 3.0;
            case "HIGH" -> 2.0;
            case "MEDIUM" -> 1.0;
            default -> 0.0;
        };
        score += switch (loadLevel) {
            case "CRITICAL" -> 2.0;
            case "HIGH" -> 1.5;
            case "NORMAL" -> 0.7;
            default -> 0.0;
        };
        score += switch (durationCategory) {
            case "LONG" -> 1.0;
            case "NORMAL" -> 0.5;
            default -> 0.0;
        };
        if (request.getGuestsCount() >= 6) {
            score += 1.0;
        }
        if (request.getNearWindow()) {
            score += 0.5;
        }

        return Math.min(10.0, Math.round(score * 10.0) / 10.0);
    }

    private String buildRecommendation(AnalyzeReservationRequest request, String loadLevel,
                                       String depositCategory, String durationCategory, double priorityScore) {
        if ("CRITICAL".equals(loadLevel)) {
            return "High load: confirm timing and prepare staff in advance";
        }
        if ("VIP".equals(depositCategory)) {
            return "Prepare VIP service and confirm deposit payment";
        }
        if ("LONG".equals(durationCategory) && request.getGuestsCount() >= 4) {
            return "Long group reservation: prepare table before guest arrival";
        }
        if (priorityScore >= 8.0) {
            return "Important reservation: check details before visit";
        }
        return "Standard reservation: no special action required";
    }

    private long durationMinutes(String startTime, String endTime) {
        try {
            return Duration.between(LocalDateTime.parse(startTime), LocalDateTime.parse(endTime)).toMinutes();
        } catch (Exception e) {
            return 0;
        }
    }
}
