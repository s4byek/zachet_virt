package edu.rutmiit.reservation.service.graphql.types;

import edu.rutmiit.reservation.apicontract.dto.HallType;

public record TableFilterGql(
        HallType hallType,
        Boolean nearWindow
) {}
