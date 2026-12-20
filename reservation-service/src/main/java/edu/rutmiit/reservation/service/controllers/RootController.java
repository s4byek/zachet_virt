package edu.rutmiit.reservation.service.controllers;

import org.springframework.hateoas.RepresentationModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.linkTo;
import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.methodOn;


@RestController
public class RootController {

    @GetMapping("/")
    public RepresentationModel<?> root() {
        return new RepresentationModel<>()
                .add(linkTo(methodOn(TableController.class).getAllTables(null, null, 0, 20)).withRel("tables"))
                .add(linkTo(methodOn(ReservationController.class).getAllReservations(null, 0, 20)).withRel("reservations"));
    }
}
