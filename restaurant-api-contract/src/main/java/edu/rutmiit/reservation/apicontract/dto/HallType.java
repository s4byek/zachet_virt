package edu.rutmiit.reservation.apicontract.dto;

import io.swagger.v3.oas.annotations.media.Schema;


@Schema(description = "Тип зала ресторана")
public enum HallType {
    MAIN,
    VIP
}
