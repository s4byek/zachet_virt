package edu.rutmiit.reservation.apicontract.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;


@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Стандартный ответ об ошибке")
public record ErrorResponse(
        int status,
        String type,
        String title,
        String detail,
        String instance,
        Instant timestamp,
        List<FieldError> fieldErrors
) {
    /**
     * Ошибка валидации конкретного поля.
     */
    public record FieldError(
            String field,
            Object rejectedValue,
            String message
    ) {}
}
