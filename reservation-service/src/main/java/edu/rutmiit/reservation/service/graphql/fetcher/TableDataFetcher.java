package edu.rutmiit.reservation.service.graphql.fetcher;

import com.netflix.graphql.dgs.DgsComponent;
import com.netflix.graphql.dgs.DgsQuery;
import com.netflix.graphql.dgs.InputArgument;
import edu.rutmiit.reservation.apicontract.dto.PagedResponse;
import edu.rutmiit.reservation.apicontract.dto.RestaurantTableResponse;
import edu.rutmiit.reservation.service.graphql.types.*;
import edu.rutmiit.reservation.service.service.TableService;


@DgsComponent
public class TableDataFetcher {

    private final TableService tableService;

    public TableDataFetcher(TableService tableService) {
        this.tableService = tableService;
    }

    @DgsQuery
    public RestaurantTableResponse table(@InputArgument String id) {
        return tableService.findById(Long.parseLong(id));
    }

    @DgsQuery
    public TableConnectionGql tables(@InputArgument TableFilterGql filter,
                                     @InputArgument Integer page,
                                     @InputArgument Integer size) {
        int pageNum = page != null ? page : 0;
        int pageSize = size != null ? size : 20;
        PagedResponse<RestaurantTableResponse> paged = tableService.findAll(
                filter != null ? filter.hallType() : null,
                filter != null ? filter.nearWindow() : null,
                pageNum,
                pageSize
        );
        return toConnection(paged);
    }

    @DgsQuery
    public TableConnectionGql availableTables(@InputArgument AvailableTablesInputGql input,
                                              @InputArgument Integer page,
                                              @InputArgument Integer size) {
        int pageNum = page != null ? page : 0;
        int pageSize = size != null ? size : 20;
        PagedResponse<RestaurantTableResponse> paged = tableService.findAvailable(
                input.startTime(),
                input.endTime(),
                input.guestsCount(),
                input.hallType(),
                input.nearWindow(),
                pageNum,
                pageSize
        );
        return toConnection(paged);
    }

    private TableConnectionGql toConnection(PagedResponse<RestaurantTableResponse> paged) {
        return new TableConnectionGql(
                paged.content(),
                new PageInfoGql(paged.pageNumber(), paged.pageSize(), paged.totalPages(), paged.last()),
                (int) paged.totalElements()
        );
    }
}
