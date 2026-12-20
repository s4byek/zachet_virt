package edu.rutmiit.reservation.service.controllers;

import edu.rutmiit.reservation.apicontract.dto.*;
import edu.rutmiit.reservation.apicontract.endpoints.ReservationApi;
import edu.rutmiit.reservation.service.assemblers.ReservationModelAssembler;
import edu.rutmiit.reservation.service.service.ReservationService;
import edu.rutmiit.reservation.service.service.IdempotentReservationService;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PagedResourcesAssembler;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST-контроллер бронирований.
 */
@RestController
public class ReservationController implements ReservationApi {

    private final ReservationService reservationService;
    private final ReservationModelAssembler reservationModelAssembler;
    private final PagedResourcesAssembler<ReservationResponse> pagedResourcesAssembler;
    private final IdempotentReservationService idempotentReservations;

    public ReservationController(ReservationService reservationService,
                                 ReservationModelAssembler reservationModelAssembler,
                                 PagedResourcesAssembler<ReservationResponse> pagedResourcesAssembler,
                                 IdempotentReservationService idempotentReservations) {
        this.reservationService = reservationService;
        this.reservationModelAssembler = reservationModelAssembler;
        this.pagedResourcesAssembler = pagedResourcesAssembler;
        this.idempotentReservations = idempotentReservations;
    }

    @Override
    public PagedModel<EntityModel<ReservationResponse>> getAllReservations(ReservationStatus status, int page, int size) {
        PagedResponse<ReservationResponse> paged = reservationService.findAll(status, page, size);
        Page<ReservationResponse> springPage = new PageImpl<>(
                paged.content(),
                PageRequest.of(paged.pageNumber(), paged.pageSize()),
                paged.totalElements()
        );
        return pagedResourcesAssembler.toModel(springPage, reservationModelAssembler);
    }

    @Override
    public EntityModel<ReservationResponse> getReservationById(Long id) {
        return reservationModelAssembler.toModel(reservationService.findById(id));
    }

    @Override
    public ResponseEntity<EntityModel<ReservationResponse>> createReservation(ReservationRequest request) {
        ReservationResponse created = reservationService.create(request);
        EntityModel<ReservationResponse> model = reservationModelAssembler.toModel(created);
        return ResponseEntity
                .created(model.getRequiredLink("self").toUri())
                .body(model);
    }

    @Override
    public ResponseEntity<EntityModel<ReservationResponse>> createReservationIdempotent(String key, ReservationRequest request) {
        if (!key.matches("(?i)^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key должен быть полным UUID без кавычек");
        }
        var result = idempotentReservations.create(UUID.fromString(key), request);
        var model = reservationModelAssembler.toModel(result.reservation());
        return ResponseEntity.created(model.getRequiredLink("self").toUri())
                .header("Idempotency-Replayed", Boolean.toString(result.replayed())).body(model);
    }

    @Override
    public EntityModel<ReservationResponse> updateReservation(Long id, UpdateReservationRequest request) {
        return reservationModelAssembler.toModel(reservationService.update(id, request));
    }

    @Override
    public EntityModel<ReservationResponse> patchReservation(Long id, PatchReservationRequest request) {
        return reservationModelAssembler.toModel(reservationService.patch(id, request));
    }

    @Override
    public EntityModel<ReservationResponse> payReservation(Long id) {
        return reservationModelAssembler.toModel(reservationService.pay(id));
    }

    @Override
    public EntityModel<ReservationResponse> cancelReservation(Long id) {
        return reservationModelAssembler.toModel(reservationService.cancel(id));
    }
}
