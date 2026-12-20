package edu.rutmiit.reservation.service.assemblers;

import edu.rutmiit.reservation.apicontract.dto.ReservationResponse;
import edu.rutmiit.reservation.service.controllers.ReservationController;
import edu.rutmiit.reservation.service.controllers.TableController;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.server.RepresentationModelAssembler;
import org.springframework.stereotype.Component;

import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.linkTo;
import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.methodOn;

/**
 * Собирает HATEOAS-модель брони.
 */
@Component
public class ReservationModelAssembler implements RepresentationModelAssembler<ReservationResponse, EntityModel<ReservationResponse>> {

    @Override
    public EntityModel<ReservationResponse> toModel(ReservationResponse reservation) {
        EntityModel<ReservationResponse> model = EntityModel.of(reservation,
                linkTo(methodOn(ReservationController.class).getReservationById(reservation.getId())).withSelfRel(),
                linkTo(methodOn(ReservationController.class).getAllReservations(null, 0, 20)).withRel("collection"),
                linkTo(methodOn(ReservationController.class).payReservation(reservation.getId())).withRel("pay"),
                linkTo(methodOn(ReservationController.class).cancelReservation(reservation.getId())).withRel("cancel")
        );
        if (reservation.getTable() != null) {
            model.add(linkTo(methodOn(TableController.class)
                    .getTableById(reservation.getTable().getId())).withRel("table"));
        }
        return model;
    }
}
