package edu.rutmiit.reservation.service.graphql.types;

import edu.rutmiit.reservation.apicontract.dto.ReservationResponse;

import java.util.List;

public record ReservationConnectionGql(
        List<ReservationResponse> content,
        PageInfoGql pageInfo,
        int totalElements
) {}
