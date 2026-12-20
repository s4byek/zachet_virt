package edu.rutmiit.reservation.apicontract.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import org.springframework.hateoas.RepresentationModel;
import org.springframework.hateoas.server.core.Relation;

import java.time.LocalDateTime;


@Getter
@Builder(toBuilder = true)
@EqualsAndHashCode(callSuper = false)
@JsonInclude(JsonInclude.Include.NON_NULL)
@Relation(collectionRelation = "reservations", itemRelation = "reservation")
@Schema(description = "Информация о бронировании столика")
public class ReservationResponse extends RepresentationModel<ReservationResponse> {

    @Schema(description = "Уникальный идентификатор бронирования", example = "1")
    private final Long id;

    @Schema(description = "Подобранный системой столик")
    private final RestaurantTableResponse table;

    @Schema(description = "Имя гостя", example = "Ivan Bunin")
    private final String guestName;

    @Schema(description = "Телефон гостя", example = "+79990000000")
    private final String phone;

    @Schema(description = "Email гостя", example = "guest@example.com")
    private final String email;

    @Schema(description = "Количество гостей", example = "4")
    private final Integer guestsCount;

    @Schema(description = "Начало бронирования")
    private final LocalDateTime startTime;

    @Schema(description = "Окончание бронирования")
    private final LocalDateTime endTime;

    @Schema(description = "Статус бронирования", example = "PAYMENT_PENDING")
    private final ReservationStatus status;

    @Schema(description = "Итоговая сумма депозита", example = "2300")
    private final Integer depositAmount;

    @Schema(description = "Расшифровка расчета депозита")
    private final DepositBreakdownResponse depositBreakdown;

    @Schema(description = "Момент создания брони")
    private final LocalDateTime createdAt;

    @Schema(description = "Момент последнего обновления брони")
    private final LocalDateTime updatedAt;
}
