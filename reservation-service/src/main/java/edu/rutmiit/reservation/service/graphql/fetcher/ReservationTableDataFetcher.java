package edu.rutmiit.reservation.service.graphql.fetcher;

import com.netflix.graphql.dgs.DgsComponent;
import com.netflix.graphql.dgs.DgsData;
import com.netflix.graphql.dgs.DgsDataFetchingEnvironment;
import edu.rutmiit.reservation.apicontract.dto.ReservationResponse;
import edu.rutmiit.reservation.apicontract.dto.RestaurantTableResponse;
import edu.rutmiit.reservation.service.service.TableService;


@DgsComponent
public class ReservationTableDataFetcher {

    private final TableService tableService;

    public ReservationTableDataFetcher(TableService tableService) {
        this.tableService = tableService;
    }

    /**
     * Загружает столик для конкретной брони.
     *
     * Родительский объект ReservationResponse DGS передает через DgsDataFetchingEnvironment.
     * Если столик уже вложен в бронь, можно вернуть его сразу. Если бы у нас была база данных,
     * здесь был бы запрос tableService.findById(tableId).
     */
    @DgsData(parentType = "Reservation", field = "table")
    public RestaurantTableResponse table(DgsDataFetchingEnvironment dfe) {
        ReservationResponse reservation = dfe.getSource();
        if (reservation.getTable() != null) {
            return tableService.findById(reservation.getTable().getId());
        }
        return null;
    }
}
