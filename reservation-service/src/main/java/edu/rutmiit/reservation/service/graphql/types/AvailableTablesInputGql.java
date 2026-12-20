package edu.rutmiit.reservation.service.graphql.types;

import edu.rutmiit.reservation.apicontract.dto.HallType;

import java.time.LocalDateTime;

public record AvailableTablesInputGql(
        LocalDateTime startTime,
        LocalDateTime endTime,
        Integer guestsCount,
        HallType hallType,
        Boolean nearWindow
) {}
