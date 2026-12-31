package io.phoenixseal.presence.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.phoenixseal.contracts.problem.Problem;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

class GlobalExceptionHandlerTest {

  GlobalExceptionHandler handler;

  HttpServletRequest request;

  @BeforeEach
  void setUp() {
    handler = new GlobalExceptionHandler();
    request = mock(HttpServletRequest.class, RETURNS_DEEP_STUBS);
    when(request.getRequestURI()).thenReturn("/api/v1/devices/abc/heartbeat");
  }

  @Test
  void validationFailureProducesBadRequestProblem() {
    MethodArgumentNotValidException exception = mock(MethodArgumentNotValidException.class);
    BindingResult bindingResult = mock(BindingResult.class);
    when(exception.getBindingResult()).thenReturn(bindingResult);
    when(bindingResult.getFieldErrors())
        .thenReturn(
            List.of(new FieldError("heartbeatRequest", "ttlSeconds", "must not exceed 300")));

    ResponseEntity<Problem> response =
        handler.handleValidationException(exception, request);
    assertProblem(response, HttpStatus.BAD_REQUEST, "validation-failed");
  }

  @Test
  void validationFailureFallsBackWhenNoFieldErrors() {
    MethodArgumentNotValidException exception = mock(MethodArgumentNotValidException.class);
    BindingResult bindingResult = mock(BindingResult.class);
    when(exception.getBindingResult()).thenReturn(bindingResult);
    when(bindingResult.getFieldErrors()).thenReturn(List.of());

    ResponseEntity<Problem> response = handler.handleValidationException(exception, request);
    assertProblem(response, HttpStatus.BAD_REQUEST, "validation-failed");
    assertThat(response.getBody().getDetail()).isEqualTo("Validation failed");
  }

  @Test
  void responseStatusExceptionKeepsItsStatus() {
    ResponseStatusException exception =
        new ResponseStatusException(HttpStatus.NOT_FOUND, "no such presence");

    ResponseEntity<Problem> response = handler.handleResponseStatusException(exception, request);
    assertProblem(response, HttpStatus.NOT_FOUND, "error");
    assertThat(response.getBody().getDetail()).isEqualTo("no such presence");
  }

  @Test
  void unresolvableStatusCodeFallsBackToInternalServerError() {
    ResponseStatusException exception = new ResponseStatusException(HttpStatusCode.valueOf(599));

    ResponseEntity<Problem> response = handler.handleResponseStatusException(exception, request);
    assertProblem(response, HttpStatus.INTERNAL_SERVER_ERROR, "error");
  }

  @Test
  void dataAccessExceptionProducesServiceUnavailable() {
    DataAccessResourceFailureException exception =
        new DataAccessResourceFailureException("connection refused");

    ResponseEntity<Problem> response = handler.handleDataAccessException(exception, request);
    assertProblem(response, HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable");
    assertThat(response.getBody().getDetail()).isEqualTo("The database is unavailable");
  }

  @Test
  void unexpectedExceptionProducesInternalError() {
    ResponseEntity<Problem> response =
        handler.handleGenericException(new IllegalStateException("boom"), request);

    assertProblem(response, HttpStatus.INTERNAL_SERVER_ERROR, "internal-error");
    assertThat(response.getBody().getDetail()).isEqualTo("Internal error");
  }

  @Test
  void unexposedResourceProducesNotFoundProblem() {
    NoResourceFoundException exception =
        new NoResourceFoundException(
            org.springframework.http.HttpMethod.GET, "/actuator/env", "actuator/env");

    ResponseEntity<Problem> response = handler.handleNoResourceFoundException(exception, request);

    assertProblem(response, HttpStatus.NOT_FOUND, "not-found");
    assertThat(response.getBody().getDetail()).isEqualTo("Unknown route");
  }

  private void assertProblem(
      ResponseEntity<Problem> response, HttpStatus expectedStatus, String expectedCode) {
    assertThat(response.getStatusCode()).isEqualTo(expectedStatus);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);

    Problem problem = response.getBody();
    assertThat(problem).isNotNull();
    assertThat(problem.getStatus()).isEqualTo(expectedStatus.value());
    assertThat(problem.getCode()).isEqualTo(expectedCode);
    assertThat(problem.getType()).isEqualTo("urn:phoenixseal:problem:" + expectedCode);
    assertThat(problem.getTitle()).isNotBlank();
    assertThat(problem.getInstance()).isEqualTo("/api/v1/devices/abc/heartbeat");
  }
}
