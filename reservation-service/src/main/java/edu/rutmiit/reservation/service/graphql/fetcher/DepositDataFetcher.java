package edu.rutmiit.reservation.service.graphql.fetcher;

import com.netflix.graphql.dgs.DgsComponent;
import com.netflix.graphql.dgs.DgsQuery;
import com.netflix.graphql.dgs.InputArgument;
import edu.rutmiit.reservation.apicontract.dto.DepositBreakdownResponse;
import edu.rutmiit.reservation.apicontract.dto.DepositCalculationRequest;
import edu.rutmiit.reservation.service.graphql.types.DepositCalculationInputGql;
import edu.rutmiit.reservation.service.service.DepositService;

/**
 * GraphQL DataFetcher для расчета депозита.
 */
@DgsComponent
public class DepositDataFetcher {

    private final DepositService depositService;

    public DepositDataFetcher(DepositService depositService) {
        this.depositService = depositService;
    }

    @DgsQuery
    public DepositBreakdownResponse calculateDeposit(@InputArgument DepositCalculationInputGql input) {
        return depositService.calculate(new DepositCalculationRequest(
                input.guestsCount(),
                input.startTime(),
                input.endTime(),
                input.hallType(),
                input.nearWindow()
        ));
    }
}
