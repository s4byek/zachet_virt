package edu.rutmiit.reservation.apicontract.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

import java.time.LocalDateTime;


@Schema(description = "Запрос на расчет динамического депозита")
public record DepositCalculationRequest(

        @NotNull(message = "Количество гостей обязательно")
        @Min(value = 1, message = "Количество гостей должно быть не меньше 1")
        @Max(value = 30, message = "Количество гостей не может превышать 30")
        Integer guestsCount,

        @NotNull(message = "Начало бронирования обязательно")
        LocalDateTime startTime,

        @NotNull(message = "Окончание бронирования обязательно")
        LocalDateTime endTime,

        HallType hallType,

        Boolean nearWindow
) {}
