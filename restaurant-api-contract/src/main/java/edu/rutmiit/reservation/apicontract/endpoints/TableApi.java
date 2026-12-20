package edu.rutmiit.reservation.apicontract.endpoints;

import edu.rutmiit.reservation.apicontract.dto.HallType;
import edu.rutmiit.reservation.apicontract.dto.RestaurantTableResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.PagedModel;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;


@Tag(name = "Tables", description = "Столики ресторана и поиск доступных столов")
@RequestMapping(
        value = "/api/tables",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public interface TableApi {

    @Operation(summary = "Список всех столиков")
    @GetMapping
    PagedModel<EntityModel<RestaurantTableResponse>> getAllTables(
            @Parameter(description = "Фильтр по типу зала") @RequestParam(required = false) HallType hallType,
            @Parameter(description = "Фильтр по столику у окна") @RequestParam(required = false) Boolean nearWindow,
            @Parameter(description = "Номер страницы") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Размер страницы") @RequestParam(defaultValue = "20") int size
    );

    @Operation(summary = "Получить столик по ID")
    @GetMapping("/{id}")
    EntityModel<RestaurantTableResponse> getTableById(
            @Parameter(description = "ID столика", required = true, example = "1") @PathVariable Long id
    );

    @Operation(
            summary = "Найти доступные столики",
            description = "Возвращает свободные столы, подходящие по вместимости, залу и признаку 'у окна'."
    )
    @GetMapping("/available")
    PagedModel<EntityModel<RestaurantTableResponse>> getAvailableTables(
            @RequestParam LocalDateTime startTime,
            @RequestParam LocalDateTime endTime,
            @RequestParam int guestsCount,
            @RequestParam(required = false) HallType hallType,
            @RequestParam(required = false) Boolean nearWindow,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    );
}
