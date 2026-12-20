package edu.rutmiit.reservation.service.graphql.fetcher;

import com.netflix.graphql.dgs.DgsComponent;
import com.netflix.graphql.dgs.DgsMutation;
import com.netflix.graphql.dgs.DgsQuery;
import com.netflix.graphql.dgs.InputArgument;
import edu.rutmiit.reservation.apicontract.dto.*;
import edu.rutmiit.reservation.service.graphql.types.*;
import edu.rutmiit.reservation.service.service.ReservationService;

/**
 * GraphQL DataFetcher для бронирований.
 */
@DgsComponent
public class ReservationDataFetcher {

    private final ReservationService reservationService;

    public ReservationDataFetcher(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    @DgsQuery
    public ReservationResponse reservation(@InputArgument String id) {
        return reservationService.findById(Long.parseLong(id));
    }

    @DgsQuery
    public ReservationConnectionGql reservations(@InputArgument ReservationStatus status,
                                                 @InputArgument Integer page,
                                                 @InputArgument Integer size) {
        int pageNum = page != null ? page : 0;
        int pageSize = size != null ? size : 20;
        PagedResponse<ReservationResponse> paged = reservationService.findAll(status, pageNum, pageSize);
        return new ReservationConnectionGql(
                paged.content(),
                new PageInfoGql(paged.pageNumber(), paged.pageSize(), paged.totalPages(), paged.last()),
                (int) paged.totalElements()
        );
    }

    @DgsMutation
    public ReservationResponse createReservation(@InputArgument CreateReservationInputGql input) {
        return reservationService.create(new ReservationRequest(
                input.guestName(),
                input.phone(),
                input.email(),
                input.guestsCount(),
                input.startTime(),
                input.endTime(),
                input.hallType(),
                input.nearWindow()
        ));
    }

    @DgsMutation
    public ReservationResponse updateReservation(@InputArgument String id,
                                                 @InputArgument UpdateReservationInputGql input) {
        return reservationService.update(Long.parseLong(id), new UpdateReservationRequest(
                input.guestName(),
                input.phone(),
                input.email(),
                input.guestsCount(),
                input.startTime(),
                input.endTime(),
                input.hallType(),
                input.nearWindow()
        ));
    }

    @DgsMutation
    public ReservationResponse payReservation(@InputArgument String id) {
        return reservationService.pay(Long.parseLong(id));
    }

    @DgsMutation
    public ReservationResponse cancelReservation(@InputArgument String id) {
        return reservationService.cancel(Long.parseLong(id));
    }
}
