package io.phoenixseal.presence.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.phoenixseal.contracts.problem.Problem;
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
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.test.StepVerifier;

class GlobalExceptionHandlerTest {

  GlobalExceptionHandler handler;

  ServerWebExchange exchange;

  @BeforeEach
  void setUp() {
    handler = new GlobalExceptionHandler();
    exchange = mock(ServerWebExchange.class, RETURNS_DEEP_STUBS);
    when(exchange.getRequest().getPath().value()).thenReturn("/api/v1/devices/abc/heartbeat");
  }

  @Test
  void validationFailureProducesBadRequestProblem() {
    WebExchangeBindException exception = mock(WebExchangeBindException.class);
    BindingResult bindingResult = mock(BindingResult.class);
    when(exception.getBindingResult()).thenReturn(bindingResult);
    when(bindingResult.getFieldErrors())
        .thenReturn(
            List.of(new FieldError("heartbeatRequest", "ttlSeconds", "must not exceed 300")));

    StepVerifier.create(handler.handleValidationException(exception, exchange))
        .assertNext(
            response -> assertProblem(response, HttpStatus.BAD_REQUEST, "validation-failed"))
        .verifyComplete();
  }

  @Test
  void validationFailureFallsBackWhenNoFieldErrors() {
    WebExchangeBindException exception = mock(WebExchangeBindException.class);
    BindingResult bindingResult = mock(BindingResult.class);
    when(exception.getBindingResult()).thenReturn(bindingResult);
    when(bindingResult.getFieldErrors()).thenReturn(List.of());

    StepVerifier.create(handler.handleValidationException(exception, exchange))
        .assertNext(
            response -> {
              assertProblem(response, HttpStatus.BAD_REQUEST, "validation-failed");
              assertThat(response.getBody().getDetail()).isEqualTo("Validation failed");
            })
        .verifyComplete();
  }

  @Test
  void responseStatusExceptionKeepsItsStatus() {
    ResponseStatusException exception =
        new ResponseStatusException(HttpStatus.NOT_FOUND, "no such presence");

    StepVerifier.create(handler.handleResponseStatusException(exception, exchange))
        .assertNext(
            response -> {
              assertProblem(response, HttpStatus.NOT_FOUND, "error");
              assertThat(response.getBody().getDetail()).isEqualTo("no such presence");
            })
        .verifyComplete();
  }

  @Test
  void unresolvableStatusCodeFallsBackToInternalServerError() {
    ResponseStatusException exception = new ResponseStatusException(HttpStatusCode.valueOf(599));

    StepVerifier.create(handler.handleResponseStatusException(exception, exchange))
        .assertNext(response -> assertProblem(response, HttpStatus.INTERNAL_SERVER_ERROR, "error"))
        .verifyComplete();
  }

  @Test
  void dataAccessExceptionProducesServiceUnavailable() {
    DataAccessResourceFailureException exception =
        new DataAccessResourceFailureException("connection refused");

    StepVerifier.create(handler.handleDataAccessException(exception, exchange))
        .assertNext(
            response -> {
              assertProblem(response, HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable");
              assertThat(response.getBody().getDetail()).isEqualTo("The database is unavailable");
            })
        .verifyComplete();
  }

  @Test
  void unexpectedExceptionProducesInternalError() {
    StepVerifier.create(handler.handleGenericException(new IllegalStateException("boom"), exchange))
        .assertNext(
            response -> {
              assertProblem(response, HttpStatus.INTERNAL_SERVER_ERROR, "internal-error");
              assertThat(response.getBody().getDetail()).isEqualTo("Internal error");
            })
        .verifyComplete();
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
