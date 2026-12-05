package io.phoenixseal.gateway;

import io.phoenixseal.common.CorrelationIdHolder;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * WebFlux correlation-ID filter: adopts a valid incoming {@code X-Correlation-ID}, otherwise
 * generates a v4 UUID, binds it to the MDC, forwards it downstream and echoes it on the response.
 * Invalid headers are replaced, never rejected (ADR-0002 &#167;7).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GatewayCorrelationIdFilter implements WebFilter {

  private static final String HEADER = "X-Correlation-ID";

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    String headerValue = exchange.getRequest().getHeaders().getFirst(HEADER);
    final String correlationId =
        CorrelationIdHolder.isValid(headerValue) ? headerValue : CorrelationIdHolder.generate();
    exchange
        .getAttributes()
        .put("phoenixseal.originalPath", exchange.getRequest().getPath().value());
    CorrelationIdHolder.set(correlationId);
    ServerWebExchange mutated =
        exchange
            .mutate()
            .request(exchange.getRequest().mutate().header(HEADER, correlationId).build())
            .build();
    return chain
        .filter(mutated)
        .doFinally(signal -> {
          exchange.getResponse().getHeaders().set(HEADER, correlationId);
          CorrelationIdHolder.clear();
        });
  }
}
