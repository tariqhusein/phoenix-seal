package io.phoenixseal.presence.web;

import io.phoenixseal.common.CorrelationIdHolder;
import io.phoenixseal.contracts.problem.Problem;
import io.phoenixseal.contracts.problem.ProblemField;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Global exception handler for presence-service (WebFlux). Maps every failure into RFC 7807
 * application/problem+json.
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
   * @param exchange the current exchange
   * @return a problem response describing the validation failure
   */
  @ExceptionHandler(WebExchangeBindException.class)
  public Mono<ResponseEntity<Problem>> handleValidationException(
      WebExchangeBindException ex, ServerWebExchange exchange) {
    String detail =
        ex.getBindingResult().getFieldErrors().stream()
            .map(e -> e.getField() + ": " + e.getDefaultMessage())
            .reduce((a, b) -> a + "; " + b)
            .orElse("Validation failed");

    return Mono.just(
        buildProblemResponse(
            exchange, HttpStatus.BAD_REQUEST, "validation-failed", detail, List.of()));
  }

  /**
   * Handles exceptions carrying an HTTP status.
   *
   * @param ex the status exception
   * @param exchange the current exchange
   * @return a problem response with the exception's status
   */
  @ExceptionHandler(ResponseStatusException.class)
  public Mono<ResponseEntity<Problem>> handleResponseStatusException(
      ResponseStatusException ex, ServerWebExchange exchange) {
    HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
    if (status == null) {
      status = HttpStatus.INTERNAL_SERVER_ERROR;
    }
    return Mono.just(buildProblemResponse(exchange, status, "error", ex.getReason(), List.of()));
  }

  /**
   * Handles database access failures.
   *
   * @param ex the data access exception
   * @param exchange the current exchange
   * @return a problem response indicating the service is unavailable
   */
  @ExceptionHandler(DataAccessException.class)
  public Mono<ResponseEntity<Problem>> handleDataAccessException(
      DataAccessException ex, ServerWebExchange exchange) {
    LOG.warn("Database error for {}", exchange.getRequest().getPath(), ex);
    return Mono.just(
        buildProblemResponse(
            exchange,
            HttpStatus.SERVICE_UNAVAILABLE,
            "service-unavailable",
            "The database is unavailable",
            List.of()));
  }

  /**
   * Handles any otherwise unhandled exception.
   *
   * @param ex the exception
   * @param exchange the current exchange
   * @return a problem response indicating an internal error
   */
  @ExceptionHandler(Exception.class)
  public Mono<ResponseEntity<Problem>> handleGenericException(
      Exception ex, ServerWebExchange exchange) {
    LOG.error("Unhandled exception for {}", exchange.getRequest().getPath(), ex);
    return Mono.just(
        buildProblemResponse(
            exchange,
            HttpStatus.INTERNAL_SERVER_ERROR,
            "internal-error",
            "Internal error",
            List.of()));
  }

  private ResponseEntity<Problem> buildProblemResponse(
      ServerWebExchange exchange,
      HttpStatus status,
      String code,
      String detail,
      List<ProblemField> errors) {
    Problem problem = new Problem();
    problem.setType("urn:phoenixseal:problem:" + code);
    problem.setTitle(TITLES.getOrDefault(code, "Error"));
    problem.setStatus(status.value());
    problem.setDetail(detail);
    problem.setInstance(exchange.getRequest().getPath().value());
    problem.setCode(code);
    problem.setCorrelationId(CorrelationIdHolder.get());
    if (errors != null && !errors.isEmpty()) {
      problem.setErrors(errors);
    }
    return ResponseEntity.status(status).contentType(PROBLEM_JSON).body(problem);
  }

  private static ProblemField field(String pointer, String code, String detail) {
    ProblemField f = new ProblemField();
    f.setPointer(pointer);
    f.setCode(code);
    f.setDetail(detail);
    return f;
  }
}
