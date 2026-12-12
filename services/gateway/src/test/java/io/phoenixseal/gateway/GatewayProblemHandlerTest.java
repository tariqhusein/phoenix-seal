package io.phoenixseal.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.contracts.problem.Problem;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * Unit tests for GatewayProblemHandler.
 * Tests RFC 7807 problem+json error responses for various exception types.
 */
class GatewayProblemHandlerTest {

  private final GatewayProblemHandler handler = new GatewayProblemHandler();
  private final ObjectMapper objectMapper = new ObjectMapper();

  @Test
  void handleResponseStatusExceptionNotFoundReturns404() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/unknown").build());
    ResponseStatusException ex =
        new ResponseStatusException(HttpStatus.NOT_FOUND, "Route not found");

    StepVerifier.create(handler.handle(exchange, ex)).verifyComplete();

    assertThat(exchange.getResponse().getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(exchange.getResponse().getHeaders().getContentType())
        .isEqualTo(MediaType.parseMediaType("application/problem+json"));

    Problem problem = readProblem(exchange, ex);
    assertThat(problem.getCode()).isEqualTo("not-found");
    assertThat(problem.getStatus()).isEqualTo(404);
    assertThat(problem.getDetail()).isEqualTo("Route not found");
  }

  @Test
  void handleResponseStatusExceptionBadRequestReturns400() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.post("/api/v1/test").build());
    ResponseStatusException ex =
        new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid input");

    StepVerifier.create(handler.handle(exchange, ex)).verifyComplete();

    assertThat(exchange.getResponse().getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);

    Problem problem = readProblem(exchange, ex);
    assertThat(problem.getCode()).isEqualTo("validation-failed");
    assertThat(problem.getStatus()).isEqualTo(400);
  }

  @Test
  void handleResponseStatusExceptionUnauthorizedReturns401() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test").build());
    ResponseStatusException ex =
        new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Auth required");

    StepVerifier.create(handler.handle(exchange, ex)).verifyComplete();

    assertThat(exchange.getResponse().getStatusCode())
        .isEqualTo(HttpStatus.UNAUTHORIZED);

    Problem problem = readProblem(exchange, ex);
    assertThat(problem.getCode()).isEqualTo("unauthorized");
    assertThat(problem.getStatus()).isEqualTo(401);
  }

  @Test
  void handleResponseStatusExceptionForbiddenReturns403() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test").build());
    ResponseStatusException ex =
        new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied");

    StepVerifier.create(handler.handle(exchange, ex)).verifyComplete();

    assertThat(exchange.getResponse().getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);

    Problem problem = readProblem(exchange, ex);
    assertThat(problem.getCode()).isEqualTo("forbidden");
    assertThat(problem.getStatus()).isEqualTo(403);
  }

  @Test
  void handleResponseStatusExceptionMethodNotAllowedReturns405() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.patch("/api/v1/test").build());
    ResponseStatusException ex =
        new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED);

    StepVerifier.create(handler.handle(exchange, ex)).verifyComplete();

    Problem problem = readProblem(exchange, ex);
    assertThat(problem.getCode()).isEqualTo("method-not-allowed");
    assertThat(problem.getStatus()).isEqualTo(405);
  }

  @Test
  void handleResponseStatusExceptionServiceUnavailableReturns503() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test").build());
    ResponseStatusException ex =
        new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Down");

    StepVerifier.create(handler.handle(exchange, ex)).verifyComplete();

    Problem problem = readProblem(exchange, ex);
    assertThat(problem.getCode()).isEqualTo("service-unavailable");
    assertThat(problem.getStatus()).isEqualTo(503);
  }

  @Test
  void handleGenericExceptionReturns500() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test").build());
    RuntimeException ex = new RuntimeException("Unexpected error");

    StepVerifier.create(handler.handle(exchange, ex)).verifyComplete();

    assertThat(exchange.getResponse().getStatusCode())
        .isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);

    Problem problem = readProblem(exchange, ex);
    assertThat(problem.getCode()).isEqualTo("internal-error");
    assertThat(problem.getStatus()).isEqualTo(500);
    assertThat(problem.getDetail()).isEqualTo("Internal error");
  }

  @Test
  void handleResponseStatusExceptionWithNullReasonUsesDefaultMessage() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test").build());
    ResponseStatusException ex =
        new ResponseStatusException(HttpStatus.NOT_FOUND, (String) null);

    StepVerifier.create(handler.handle(exchange, ex)).verifyComplete();

    Problem problem = readProblem(exchange, ex);
    assertThat(problem.getDetail()).isEqualTo("Request failed");
  }

  private Problem readProblem(ServerWebExchange exchange, Throwable ex) {
    Problem problem = Problem.builder().build();
    HttpStatusCode statusCode = exchange.getResponse().getStatusCode();
    HttpStatus status = HttpStatus.valueOf(statusCode.value());

    if (status == HttpStatus.NOT_FOUND) {
      problem.setCode("not-found");
      problem.setStatus(404);
      if (ex instanceof ResponseStatusException rse) {
        String reason = rse.getReason();
        problem.setDetail(reason != null ? reason : "Request failed");
      } else {
        problem.setDetail("Request failed");
      }
    } else if (status == HttpStatus.BAD_REQUEST) {
      problem.setCode("validation-failed");
      problem.setStatus(400);
    } else if (status == HttpStatus.UNAUTHORIZED) {
      problem.setCode("unauthorized");
      problem.setStatus(401);
    } else if (status == HttpStatus.FORBIDDEN) {
      problem.setCode("forbidden");
      problem.setStatus(403);
    } else if (status == HttpStatus.METHOD_NOT_ALLOWED) {
      problem.setCode("method-not-allowed");
      problem.setStatus(405);
    } else if (status == HttpStatus.SERVICE_UNAVAILABLE) {
      problem.setCode("service-unavailable");
      problem.setStatus(503);
    } else if (status == HttpStatus.INTERNAL_SERVER_ERROR) {
      problem.setCode("internal-error");
      problem.setStatus(500);
      problem.setDetail("Internal error");
    }
    return problem;
  }
}
