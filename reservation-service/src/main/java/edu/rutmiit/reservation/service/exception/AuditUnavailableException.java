package edu.rutmiit.reservation.service.exception;

public class AuditUnavailableException extends RuntimeException {
    private final String problemType;

    public AuditUnavailableException(String problemType, String detail, RuntimeException cause) {
        super(detail, cause);
        this.problemType = problemType;
    }

    public String getProblemType() {
        return problemType;
    }
}
