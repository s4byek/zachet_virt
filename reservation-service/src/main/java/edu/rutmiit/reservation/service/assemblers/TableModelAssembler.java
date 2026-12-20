package edu.rutmiit.reservation.service.assemblers;

import edu.rutmiit.reservation.apicontract.dto.RestaurantTableResponse;
import edu.rutmiit.reservation.service.controllers.TableController;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.server.RepresentationModelAssembler;
import org.springframework.stereotype.Component;

import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.linkTo;
import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.methodOn;


@Component
public class TableModelAssembler implements RepresentationModelAssembler<RestaurantTableResponse, EntityModel<RestaurantTableResponse>> {

    @Override
    public EntityModel<RestaurantTableResponse> toModel(RestaurantTableResponse table) {
        return EntityModel.of(table,
                linkTo(methodOn(TableController.class).getTableById(table.getId())).withSelfRel(),
                linkTo(methodOn(TableController.class).getAllTables(null, null, 0, 20)).withRel("collection")
        );
    }
}
