package io.phoenixseal.gateway;

import io.phoenixseal.contracts.problem.Problem;
import io.phoenixseal.contracts.problem.ProblemField;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;

/**
 * Maps gateway routing and processing failures to RFC 7807
 * {@code application/problem+json} so the gateway's no-route 404 and dead-route
 * 503 use the problem shape (ADR-0002 &#167;6, R10).
 */
@Component
public class GatewayProblemHandler implements WebExceptionHandler {

  private static final Logger LOG = LoggerFactory.getLogger(GatewayProblemHandler.class);

  @Override
  public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
    ServerHttpResponse response = exchange.getResponse();
    response.getHeaders().setContentType(MediaType.parseMediaType("application/problem+json"));

    int status;
    String code;
    String detail;

    if (ex instanceof ResponseStatusException rse) {
      status = rse.getStatusCode().value();
      code = statusCodeCode(status);
      detail = rse.getReason() != null ? rse.getReason() : "Request failed";
    } else {
      LOG.warn("Gateway unhandled failure for {}", exchange.getRequest().getURI(), ex);
      status = 500;
      code = "internal-error";
      detail = "Internal error";
    }

    List<ProblemField> errors = List.of();

    Problem problem = Problem.builder().build();
    problem.setType("urn:phoenixseal:problem:" + code);
    problem.setTitle(HttpStatus.valueOf(status).getReasonPhrase());
    problem.setStatus(status);
    problem.setDetail(detail);
    problem.setInstance(exchange.getRequest().getURI().getPath());
    problem.setCode(code);
    problem.setErrors(errors);

    byte[] body;
    try {
      body = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsBytes(problem);
    } catch (Exception e) {
      body =
          ("{\"type\":\"urn:phoenixseal:problem:" + code + "\",\"status\":" + status + "}")
              .getBytes();
    }

    response.setStatusCode(HttpStatus.valueOf(status));
    return response
        .writeWith(Mono.just(response.bufferFactory().wrap(body)))
        .then();
  }

  private static String statusCodeCode(int status) {
    return switch (status) {
      case 400 -> "validation-failed";
      case 401 -> "unauthorized";
      case 403 -> "forbidden";
      case 404 -> "not-found";
      case 405 -> "method-not-allowed";
      case 415 -> "unsupported-media-type";
      case 429 -> "rate-limited";
      case 503 -> "service-unavailable";
      default -> "internal-error";
    };
  }
}
