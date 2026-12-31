package io.phoenixseal.common.web;

import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.reactive.HandlerMapping;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * WebFlux filter that emits one INFO log line per HTTP request with the HTTP method, templated
 * route pattern, response status and elapsed duration. Query strings, headers and bodies are
 * never logged.
 */
public class ReactiveRequestLoggingFilter implements WebFilter, Ordered {

  /** Filter order, after the gateway correlation-ID filter. */
  public static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 20;

  private static final Logger LOG = LoggerFactory.getLogger(ReactiveRequestLoggingFilter.class);

  @Override
  public int getOrder() {
    return ORDER;
  }

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    long startNanos = System.nanoTime();
    return chain.filter(exchange).doFinally(signal -> logRequest(exchange, startNanos));
  }

  private void logRequest(ServerWebExchange exchange, long startNanos) {
    long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    Object pattern = exchange.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
    String path =
        pattern != null ? pattern.toString() : exchange.getRequest().getPath().value();
    HttpStatusCode status = exchange.getResponse().getStatusCode();
    int statusCode = status != null ? status.value() : 0;
    LOG.info(
        "http_request method={} path={} status={} durationMs={}",
        exchange.getRequest().getMethod().name(),
        path,
        statusCode,
        durationMs);
  }
}
