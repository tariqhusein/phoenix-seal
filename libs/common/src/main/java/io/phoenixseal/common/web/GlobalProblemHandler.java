package io.phoenixseal.common.web;

import io.phoenixseal.common.CorrelationIdHolder;
import io.phoenixseal.contracts.problem.Problem;
import io.phoenixseal.contracts.problem.ProblemField;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Maps every failure into RFC 7807 application/problem+json (ADR-0002 &#167;6). {@code detail}
 * strings are authored constants; no ciphertext, plaintext, keys, tokens, stack traces or SQL ever
 * reach the client.
 */
@RestControllerAdvice
public class GlobalProblemHandler {

  private static final Logger LOG = LoggerFactory.getLogger(GlobalProblemHandler.class);

  private static final MediaType PROBLEM_JSON =
      MediaType.parseMediaType("application/problem+json");

  private static final Map<String, String> TITLES =
      new LinkedHashMap<>() {
        private static final long serialVersionUID = 1L;

        {
          put("validation-failed", "Request validation failed");
          put("unauthorized", "Unauthorized");
          put("forbidden", "Forbidden");
          put("not-found", "Not found");
          put("idempotency-conflict", "Idempotency key reused with a different body");
          put("payload-too-large", "Payload too large");
          put("unsupported-media-type", "Unsupported media type");
          put("method-not-allowed", "Method not allowed");
          put("rate-limited", "Rate limited");
          put("internal-error", "Internal error");
          put("service-unavailable", "Service unavailable");
        }
      };

  /** Renders a rejected request with its carried status, code, and field errors. */
  @ExceptionHandler(RequestRejectedException.class)
  public ResponseEntity<Problem> handle(
      RequestRejectedException ex, HttpServletRequest request, HttpServletResponse response) {
    if (ex.getStatus() == 401) {
      response.setHeader("WWW-Authenticate", "Bearer");
    }
    return status(
        ex.getStatus(),
        ex.getCode(),
        ex.getDetail(),
        request.getRequestURI(),
        ex.getErrors(),
        response);
  }

  /** Renders an authentication failure as 401 with {@code WWW-Authenticate}. */
  @ExceptionHandler(io.phoenixseal.common.security.SharedSecretJwtException.class)
  public ResponseEntity<Problem> handle(
      io.phoenixseal.common.security.SharedSecretJwtException ex,
      HttpServletRequest request,
      HttpServletResponse response) {
    response.setHeader("WWW-Authenticate", "Bearer");
    return status(
        401, "unauthorized", ex.getMessage(), request.getRequestURI(), List.of(), response);
  }

  /** Maps an unreadable request body to 400 validation-failed. */
  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<Problem> handle(
      HttpMessageNotReadableException ex, HttpServletRequest request) {
    return status(
        400,
        "validation-failed",
        "The request body is not acceptable",
        request.getRequestURI(),
        List.of(field("/", "invalid-format", "malformed request body")));
  }

  /** Maps an unsupported request content type to 415. */
  @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
  public ResponseEntity<Problem> handle(
      HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
    return status(
        415,
        "unsupported-media-type",
        "Content-Type must be application/json",
        request.getRequestURI(),
        List.of());
  }

  /** Maps an unsupported HTTP method to 405 with an {@code Allow} header. */
  @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
  public ResponseEntity<Problem> handle(
      HttpRequestMethodNotSupportedException ex,
      HttpServletRequest request,
      HttpServletResponse response) {
    response.setHeader("Allow", String.join(", ", ex.getSupportedMethods()));
    return status(
        405,
        "method-not-allowed",
        "Method " + ex.getMethod() + " is not supported",
        request.getRequestURI(),
        List.of());
  }

  /** Maps an unmatched route to 404. */
  @ExceptionHandler(NoHandlerFoundException.class)
  public ResponseEntity<Problem> handle(NoHandlerFoundException ex, HttpServletRequest request) {
    return status(404, "not-found", "Unknown route", request.getRequestURI(), List.of());
  }

  /** Maps a missing static or unexposed endpoint resource to 404. */
  @ExceptionHandler(NoResourceFoundException.class)
  public ResponseEntity<Problem> handle(NoResourceFoundException ex, HttpServletRequest request) {
    return status(404, "not-found", "Unknown route", request.getRequestURI(), List.of());
  }

  /** Maps a type-mismatched request parameter (e.g. bigint cursor vs int) to 400. */
  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  public ResponseEntity<Problem> handle(
      MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
    return status(
        400,
        "validation-failed",
        "Invalid request parameter value",
        request.getRequestURI(),
        List.of(field(
            ex.getName() != null ? ex.getName() : "/",
            "invalid-format",
            "Parameter value is not acceptable")));
  }

  /** Maps a database failure to 503 without leaking its cause. */
  @ExceptionHandler(DataAccessException.class)
  public ResponseEntity<Problem> handle(DataAccessException ex, HttpServletRequest request) {
    return status(
        503,
        "service-unavailable",
        "The database is unavailable",
        request.getRequestURI(),
        List.of());
  }

  /** Logs and maps any unhandled failure to 500 internal-error. */
  @ExceptionHandler(Exception.class)
  public ResponseEntity<Problem> handle(Exception ex, HttpServletRequest request) {
    LOG.warn("Unhandled exception for {}", request.getRequestURI(), ex);
    return status(500, "internal-error", "Internal error", request.getRequestURI(), List.of());
  }

  private ResponseEntity<Problem> status(
      int status,
      String code,
      String detail,
      String instance,
      List<ProblemField> errors,
      HttpServletResponse response) {
    return status(status, code, detail, instance, errors);
  }

  private ResponseEntity<Problem> status(
      int status, String code, String detail, String instance, List<ProblemField> errors) {
    Problem problem = new Problem();
    problem.setType("urn:phoenixseal:problem:" + code);
    problem.setTitle(TITLES.getOrDefault(code, "Error"));
    problem.setStatus(status);
    problem.setDetail(detail);
    problem.setInstance(instance);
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
