package edu.rutmiit.reservation.apicontract.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

import java.time.LocalDateTime;


@Schema(description = "Запрос на создание бронирования")
public record ReservationRequest(

        @Schema(description = "Имя гостя", example = "Ivan Bunin", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Имя гостя не может быть пустым")
        @Size(max = 200, message = "Имя гостя не может превышать 200 символов")
        String guestName,

        @Schema(description = "Телефон гостя", example = "+79990000000", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Телефон гостя не может быть пустым")
        @Size(max = 30, message = "Телефон не может превышать 30 символов")
        String phone,

        @Schema(description = "Email гостя", example = "guest@example.com")
        @Email(message = "Некорректный формат email")
        @Size(max = 255, message = "Email не может превышать 255 символов")
        String email,

        @Schema(description = "Количество гостей", example = "4", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "Количество гостей обязательно")
        @Min(value = 1, message = "Количество гостей должно быть не меньше 1")
        @Max(value = 30, message = "Количество гостей не может превышать 30")
        Integer guestsCount,

        @Schema(description = "Начало бронирования", example = "2026-05-23T19:00:00", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "Начало бронирования обязательно")
        LocalDateTime startTime,

        @Schema(description = "Окончание бронирования", example = "2026-05-23T21:00:00", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "Окончание бронирования обязательно")
        LocalDateTime endTime,

        @Schema(description = "Желаемый тип зала. Если не передать, подходит любой зал", example = "MAIN")
        HallType hallType,

        @Schema(description = "true: у окна, false: не у окна, отсутствие значения: любое размещение", example = "true")
        Boolean nearWindow
) {}
