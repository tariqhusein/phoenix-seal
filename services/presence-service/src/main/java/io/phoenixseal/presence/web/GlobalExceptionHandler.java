package io.phoenixseal.presence.web;

import io.phoenixseal.common.CorrelationIdHolder;
import io.phoenixseal.contracts.problem.Problem;
import io.phoenixseal.contracts.problem.ProblemField;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Global exception handler for presence-service. Maps every failure into RFC 7807
 * application/problem+json.
 *
 * <p>The service runs on Spring MVC (spring-boot-starter-web arrives via the shared common
 * library and takes precedence over WebFlux), so handler signatures must be servlet-based.
 */
@ControllerAdvice
@Order(-2) // Higher precedence than default handlers
public class GlobalExceptionHandler {

  private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);
  private static final MediaType PROBLEM_JSON =
      MediaType.parseMediaType("application/problem+json");

  private static final Map<String, String> TITLES =
      Map.ofEntries(
          Map.entry("validation-failed", "Request validation failed"),
          Map.entry("unauthorized", "Unauthorized"),
          Map.entry("forbidden", "Forbidden"),
          Map.entry("not-found", "Not found"),
          Map.entry("idempotency-conflict", "Idempotency key reused with a different body"),
          Map.entry("payload-too-large", "Payload too large"),
          Map.entry("unsupported-media-type", "Unsupported media type"),
          Map.entry("method-not-allowed", "Method not allowed"),
          Map.entry("rate-limited", "Rate limited"),
          Map.entry("internal-error", "Internal error"),
          Map.entry("service-unavailable", "Service unavailable"));

  /**
   * Handles request body validation failures.
   *
   * @param ex the validation exception
   * @param request the current request
   * @return a problem response describing the validation failure
   */
  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<Problem> handleValidationException(
      MethodArgumentNotValidException ex, HttpServletRequest request) {
    String detail =
        ex.getBindingResult().getFieldErrors().stream()
            .map(e -> e.getField() + ": " + e.getDefaultMessage())
            .reduce((a, b) -> a + "; " + b)
            .orElse("Validation failed");

    return buildProblemResponse(
        request, HttpStatus.BAD_REQUEST, "validation-failed", detail, List.of());
  }

  /**
   * Handles exceptions carrying an HTTP status.
   *
   * @param ex the status exception
   * @param request the current request
   * @return a problem response with the exception's status
   */
  @ExceptionHandler(ResponseStatusException.class)
  public ResponseEntity<Problem> handleResponseStatusException(
      ResponseStatusException ex, HttpServletRequest request) {
    HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
    if (status == null) {
      status = HttpStatus.INTERNAL_SERVER_ERROR;
    }
    return buildProblemResponse(request, status, "error", ex.getReason(), List.of());
  }

  /**
   * Handles database access failures.
   *
   * @param ex the data access exception
   * @param request the current request
   * @return a problem response indicating the service is unavailable
   */
  @ExceptionHandler(DataAccessException.class)
  public ResponseEntity<Problem> handleDataAccessException(
      DataAccessException ex, HttpServletRequest request) {
    LOG.warn("Database error for {}", request.getRequestURI(), ex);
    return buildProblemResponse(
        request,
        HttpStatus.SERVICE_UNAVAILABLE,
        "service-unavailable",
        "The database is unavailable",
        List.of());
  }

  /**
   * Handles a missing static or unexposed endpoint resource as 404.
   *
   * @param ex the missing resource exception
   * @param request the current request
   * @return a problem response with 404 status
   */
  @ExceptionHandler(NoResourceFoundException.class)
  public ResponseEntity<Problem> handleNoResourceFoundException(
      NoResourceFoundException ex, HttpServletRequest request) {
    return buildProblemResponse(
        request, HttpStatus.NOT_FOUND, "not-found", "Unknown route", List.of());
  }

  /**
   * Handles any otherwise unhandled exception.
   *
   * @param ex the exception
   * @param request the current request
   * @return a problem response indicating an internal error
   */
  @ExceptionHandler(Exception.class)
  public ResponseEntity<Problem> handleGenericException(
      Exception ex, HttpServletRequest request) {
    LOG.error("Unhandled exception for {}", request.getRequestURI(), ex);
    return buildProblemResponse(
        request, HttpStatus.INTERNAL_SERVER_ERROR, "internal-error", "Internal error", List.of());
  }

  private ResponseEntity<Problem> buildProblemResponse(
      HttpServletRequest request,
      HttpStatus status,
      String code,
      String detail,
      List<ProblemField> errors) {
    Problem problem = new Problem();
    problem.setType("urn:phoenixseal:problem:" + code);
    problem.setTitle(TITLES.getOrDefault(code, "Error"));
    problem.setStatus(status.value());
    problem.setDetail(detail);
    problem.setInstance(request.getRequestURI());
    problem.setCode(code);
    problem.setCorrelationId(CorrelationIdHolder.get());
    if (errors != null && !errors.isEmpty()) {
      problem.setErrors(errors);
    }
    return ResponseEntity.status(status).contentType(PROBLEM_JSON).body(problem);
  }
}
