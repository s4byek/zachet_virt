package edu.rutmiit.reservation.apicontract.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import org.springframework.hateoas.RepresentationModel;
import org.springframework.hateoas.server.core.Relation;


@Getter
@Builder
@EqualsAndHashCode(callSuper = false)
@JsonInclude(JsonInclude.Include.NON_NULL)
@Relation(collectionRelation = "tables", itemRelation = "table")
@Schema(description = "Информация о столике ресторана")
public class RestaurantTableResponse extends RepresentationModel<RestaurantTableResponse> {

    @Schema(description = "Уникальный идентификатор столика", example = "1")
    private final Long id;

    @Schema(description = "Номер столика, понятный администратору ресторана", example = "M-01")
    private final String number;

    @Schema(description = "Тип зала", example = "MAIN")
    private final HallType hallType;

    @Schema(description = "Вместимость столика", example = "4")
    private final Integer capacity;

    @Schema(description = "Стоит ли столик у окна", example = "true")
    private final Boolean nearWindow;

    @Schema(description = "Активен ли столик для бронирования", example = "true")
    private final Boolean active;
}
