package edu.rutmiit.reservation.service.service;

import edu.rutmiit.reservation.apicontract.dto.DepositBreakdownResponse;
import edu.rutmiit.reservation.apicontract.dto.ReservationResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class DepositVisibility {
    public DepositBreakdownResponse forCalculation(DepositBreakdownResponse deposit) {
        return isOperator() ? deposit : DepositBreakdownResponse.builder()
                .roundedAmount(deposit.getRoundedAmount()).build();
    }

    public ReservationResponse forReservation(ReservationResponse reservation) {
        return isOperator() ? reservation : reservation.toBuilder().depositBreakdown(null).build();
    }

    private boolean isOperator() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.isAuthenticated()
                && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_OPERATOR".equals(authority.getAuthority()));
    }
}
