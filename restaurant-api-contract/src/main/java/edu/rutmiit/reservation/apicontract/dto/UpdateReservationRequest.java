package edu.rutmiit.reservation.apicontract.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

import java.time.LocalDateTime;


@Schema(description = "Запрос на полное обновление бронирования")
public record UpdateReservationRequest(

        @NotBlank(message = "Имя гостя не может быть пустым")
        @Size(max = 200, message = "Имя гостя не может превышать 200 символов")
        String guestName,

        @NotBlank(message = "Телефон гостя не может быть пустым")
        @Size(max = 30, message = "Телефон не может превышать 30 символов")
        String phone,

        @Email(message = "Некорректный формат email")
        @Size(max = 255, message = "Email не может превышать 255 символов")
        String email,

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
