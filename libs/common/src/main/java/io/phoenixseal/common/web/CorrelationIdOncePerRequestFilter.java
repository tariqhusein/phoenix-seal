package io.phoenixseal.common.web;

import io.phoenixseal.common.CorrelationIdHolder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Servlet correlation-ID filter: adopts a valid incoming {@code X-Correlation-ID}, otherwise
 * generates a v4 UUID, binds it to the MDC, and echoes it on the response. Invalid headers are
 * replaced, never rejected (ADR-0002 &#167;7).
 */
@Component
public class CorrelationIdOncePerRequestFilter extends OncePerRequestFilter {

  private static final Logger LOG =
      LoggerFactory.getLogger(CorrelationIdOncePerRequestFilter.class);

  private static final String HEADER = "X-Correlation-ID";

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String correlationId = request.getHeader(HEADER);
    if (!CorrelationIdHolder.isValid(correlationId)) {
      correlationId = CorrelationIdHolder.generate();
    }
    CorrelationIdHolder.set(correlationId);
    // Echo the correlation ID on the response before downstream processing so it is
    // present even when an error handler commits the response before this filter's
    // finally block runs (ADR-0002 §7). Guard against an already-committed response
    // which would throw IllegalStateException and mask the original chain exception.
    if (!response.isCommitted()) {
      response.setHeader(HEADER, correlationId);
    }
    try {
      chain.doFilter(request, response);
    } catch (Exception e) {
      LOG.warn("Correlation filter chain threw for {}", request.getRequestURI(), e);
      throw e;
    } finally {
      CorrelationIdHolder.clear();
    }
  }
}
