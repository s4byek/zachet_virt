package edu.rutmiit.reservation.apicontract.exception;


public class NoAvailableTableException extends RuntimeException {

    public NoAvailableTableException() {
        super("No available table matches reservation requirements");
    }
}
