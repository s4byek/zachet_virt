package edu.rutmiit.reservation.service.controllers;

import edu.rutmiit.reservation.apicontract.dto.DepositBreakdownResponse;
import edu.rutmiit.reservation.apicontract.dto.DepositCalculationRequest;
import edu.rutmiit.reservation.apicontract.endpoints.DepositApi;
import edu.rutmiit.reservation.service.service.DepositService;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST-контроллер расчета депозита.
 */
@RestController
public class DepositController implements DepositApi {

    private final DepositService depositService;

    public DepositController(DepositService depositService) {
        this.depositService = depositService;
    }

    @Override
    public DepositBreakdownResponse calculateDeposit(DepositCalculationRequest request) {
        return depositService.calculate(request);
    }
}
