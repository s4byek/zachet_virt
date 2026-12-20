package edu.rutmiit.reservation.service.controllers;

import edu.rutmiit.reservation.apicontract.dto.*;
import edu.rutmiit.reservation.apicontract.endpoints.TableApi;
import edu.rutmiit.reservation.service.assemblers.TableModelAssembler;
import edu.rutmiit.reservation.service.service.TableService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PagedResourcesAssembler;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.PagedModel;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;


@RestController
public class TableController implements TableApi {

    private final TableService tableService;
    private final TableModelAssembler tableModelAssembler;
    private final PagedResourcesAssembler<RestaurantTableResponse> pagedResourcesAssembler;

    public TableController(TableService tableService,
                           TableModelAssembler tableModelAssembler,
                           PagedResourcesAssembler<RestaurantTableResponse> pagedResourcesAssembler) {
        this.tableService = tableService;
        this.tableModelAssembler = tableModelAssembler;
        this.pagedResourcesAssembler = pagedResourcesAssembler;
    }

    @Override
    public PagedModel<EntityModel<RestaurantTableResponse>> getAllTables(HallType hallType, Boolean nearWindow,
                                                                         int page, int size) {
        PagedResponse<RestaurantTableResponse> paged = tableService.findAll(hallType, nearWindow, page, size);
        Page<RestaurantTableResponse> springPage = new PageImpl<>(
                paged.content(),
                PageRequest.of(paged.pageNumber(), paged.pageSize()),
                paged.totalElements()
        );
        return pagedResourcesAssembler.toModel(springPage, tableModelAssembler);
    }

    @Override
    public EntityModel<RestaurantTableResponse> getTableById(Long id) {
        return tableModelAssembler.toModel(tableService.findById(id));
    }

    @Override
    public PagedModel<EntityModel<RestaurantTableResponse>> getAvailableTables(LocalDateTime startTime,
                                                                               LocalDateTime endTime,
                                                                               int guestsCount,
                                                                               HallType hallType,
                                                                               Boolean nearWindow,
                                                                               int page,
                                                                               int size) {
        PagedResponse<RestaurantTableResponse> paged = tableService.findAvailable(
                startTime, endTime, guestsCount, hallType, nearWindow, page, size);
        Page<RestaurantTableResponse> springPage = new PageImpl<>(
                paged.content(),
                PageRequest.of(paged.pageNumber(), paged.pageSize()),
                paged.totalElements()
        );
        return pagedResourcesAssembler.toModel(springPage, tableModelAssembler);
    }
}
