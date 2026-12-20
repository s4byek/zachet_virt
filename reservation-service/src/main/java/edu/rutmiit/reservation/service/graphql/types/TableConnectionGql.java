package edu.rutmiit.reservation.service.graphql.types;

import edu.rutmiit.reservation.apicontract.dto.RestaurantTableResponse;

import java.util.List;

public record TableConnectionGql(
        List<RestaurantTableResponse> content,
        PageInfoGql pageInfo,
        int totalElements
) {}
