package edu.rutmiit.reservation.apicontract.endpoints;

import edu.rutmiit.reservation.apicontract.dto.DepositBreakdownResponse;
import edu.rutmiit.reservation.apicontract.dto.DepositCalculationRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

/**
 * REST-контракт для расчета депозита.
 */
@Tag(name = "Deposits", description = "Расчет динамического депозита")
@RequestMapping(
        value = "/api/deposits",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public interface DepositApi {

    @Operation(summary = "Предварительно рассчитать депозит")
    @PostMapping(value = "/calculate", consumes = MediaType.APPLICATION_JSON_VALUE)
    DepositBreakdownResponse calculateDeposit(@Valid @RequestBody DepositCalculationRequest request);
}
