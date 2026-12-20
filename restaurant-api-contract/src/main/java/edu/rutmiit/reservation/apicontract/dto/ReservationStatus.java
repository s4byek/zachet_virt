package edu.rutmiit.reservation.apicontract.dto;

import io.swagger.v3.oas.annotations.media.Schema;


@Schema(description = "Статус бронирования")
public enum ReservationStatus {
    CREATED,
    PAYMENT_PENDING,
    CONFIRMED,
    CANCELLED,
    EXPIRED
}
