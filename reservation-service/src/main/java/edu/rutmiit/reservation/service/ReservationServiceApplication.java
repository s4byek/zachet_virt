package edu.rutmiit.reservation.service;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.hateoas.config.EnableHypermediaSupport;


@SpringBootApplication(
        scanBasePackages = {
                "edu.rutmiit.reservation.service",
                "edu.rutmiit.reservation.apicontract",
                "edu.rutmiit.reservation.events"
        }
)
@EnableHypermediaSupport(type = EnableHypermediaSupport.HypermediaType.HAL)
public class ReservationServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(ReservationServiceApplication.class, args);
    }
}
