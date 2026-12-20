package edu.rutmiit.reservation.service.graphql.types;

import edu.rutmiit.reservation.apicontract.dto.HallType;

import java.time.LocalDateTime;

public record CreateReservationInputGql(
        String guestName,
        String phone,
        String email,
        Integer guestsCount,
        LocalDateTime startTime,
        LocalDateTime endTime,
        HallType hallType,
        Boolean nearWindow
) {}
