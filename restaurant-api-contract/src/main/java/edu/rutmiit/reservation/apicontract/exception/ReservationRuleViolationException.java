package edu.rutmiit.reservation.apicontract.exception;


public class ReservationRuleViolationException extends RuntimeException {

    public ReservationRuleViolationException(String message) {
        super(message);
    }
}
