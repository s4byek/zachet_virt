package edu.rutmiit.reservation.service.exception;

import edu.rutmiit.reservation.apicontract.dto.ErrorResponse;
import edu.rutmiit.reservation.apicontract.exception.NoAvailableTableException;
import edu.rutmiit.reservation.apicontract.exception.ResourceNotFoundException;
import edu.rutmiit.reservation.apicontract.exception.ReservationRuleViolationException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;


@ControllerAdvice
public class GlobalExceptionHandler {

    private static final String BASE_PROBLEM_URI = "https://api.example.com/problems/";

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException ex,
                                                            HttpServletRequest req) {
        return problem(HttpStatus.FORBIDDEN, "access-denied", "Access denied",
                "You cannot access this reservation", req, null);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleResourceNotFound(ResourceNotFoundException ex,
                                                                HttpServletRequest req) {
        return problem(HttpStatus.NOT_FOUND, "resource-not-found", "Resource not found", ex.getMessage(), req, null);
    }

    @ExceptionHandler(NoAvailableTableException.class)
    public ResponseEntity<ErrorResponse> handleNoAvailableTable(NoAvailableTableException ex,
                                                                HttpServletRequest req) {
        return problem(HttpStatus.CONFLICT, "no-available-table", "No available table", ex.getMessage(), req, null);
    }

    @ExceptionHandler(ReservationRuleViolationException.class)
    public ResponseEntity<ErrorResponse> handleRuleViolation(ReservationRuleViolationException ex,
                                                             HttpServletRequest req) {
        return problem(HttpStatus.BAD_REQUEST, "reservation-rule-violation", "Reservation rule violation",
                ex.getMessage(), req, null);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex,
                                                          HttpServletRequest req) {
        List<ErrorResponse.FieldError> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> new ErrorResponse.FieldError(fe.getField(), fe.getRejectedValue(), fe.getDefaultMessage()))
                .toList();

        String detail = fieldErrors.stream()
                .map(fe -> fe.field() + ": " + fe.message())
                .reduce((a, b) -> a + "; " + b)
                .orElse("Validation error");

        return problem(HttpStatus.BAD_REQUEST, "validation-error", "Validation error", detail, req, fieldErrors);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex,
                                                            HttpServletRequest req) {
        String detail = "Invalid value '" + ex.getValue() + "' for parameter '" + ex.getName() + "'";
        return problem(HttpStatus.BAD_REQUEST, "invalid-request-parameter", "Invalid request parameter",
                detail, req, null);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> handleResponseStatus(ResponseStatusException ex, HttpServletRequest req) {
        HttpStatus status = HttpStatus.valueOf(ex.getStatusCode().value());
        return problem(status, "service-status", status.getReasonPhrase(), ex.getReason(), req, null);
    }

    @ExceptionHandler(AuditUnavailableException.class)
    public ResponseEntity<ErrorResponse> handleAuditUnavailable(AuditUnavailableException ex, HttpServletRequest req) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, ex.getProblemType(),
                "Журнал аудита недоступен", ex.getMessage(), req, null);
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ErrorResponse> handleMissingHeader(MissingRequestHeaderException ex, HttpServletRequest req) {
        return problem(HttpStatus.BAD_REQUEST, "missing-header", "Missing request header",
                "Не передан заголовок " + ex.getHeaderName(), req, null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleAll(Exception ex, HttpServletRequest req) {
        org.slf4j.LoggerFactory.getLogger(GlobalExceptionHandler.class)
                .error("Request failed method={} path={}", req.getMethod(), req.getRequestURI(), ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal-error", "Internal server error",
                "Unexpected server error", req, null);
    }

    private ResponseEntity<ErrorResponse> problem(HttpStatus status, String type, String title, String detail,
                                                  HttpServletRequest req,
                                                  List<ErrorResponse.FieldError> fieldErrors) {
        return ResponseEntity
                .status(status)
                .body(new ErrorResponse(
                        status.value(),
                        BASE_PROBLEM_URI + type,
                        title,
                        detail,
                        req.getRequestURI(),
                        Instant.now(),
                        fieldErrors
                ));
    }
}
