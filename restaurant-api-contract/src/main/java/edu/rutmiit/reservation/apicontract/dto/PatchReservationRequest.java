package edu.rutmiit.reservation.apicontract.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

import java.time.LocalDateTime;


@Schema(description = "Частичное обновление бронирования (PATCH). Передайте только изменяемые поля.")
public record PatchReservationRequest(

        @Schema(description = "Новое имя гостя", example = "Ivan Petrov")
        @Size(min = 1, max = 200, message = "Имя гостя должно содержать от 1 до 200 символов")
        String guestName,

        @Schema(description = "Новый телефон гостя", example = "+79990000000")
        @Size(min = 1, max = 30, message = "Телефон должен содержать от 1 до 30 символов")
        String phone,

        @Schema(description = "Новый email гостя", example = "guest@example.com")
        @Email(message = "Некорректный формат email")
        @Size(max = 255, message = "Email не может превышать 255 символов")
        String email,

        @Schema(description = "Новое количество гостей", example = "4")
        @Min(value = 1, message = "Количество гостей должно быть не меньше 1")
        @Max(value = 30, message = "Количество гостей не может превышать 30")
        Integer guestsCount,

        @Schema(description = "Новое начало бронирования")
        LocalDateTime startTime,

        @Schema(description = "Новое окончание бронирования")
        LocalDateTime endTime,

        @Schema(description = "Новый тип зала", example = "MAIN")
        HallType hallType,

        @Schema(description = "Нужно ли место у окна", example = "true")
        Boolean nearWindow
) {}
