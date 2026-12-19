package io.phoenixseal.gateway.realtime;

import feign.RequestInterceptor;
import feign.RequestTemplate;
import io.phoenixseal.common.security.UserContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Feign configuration for conversation-service client. Adds X-Internal-Requester header and
 * propagates correlation ID.
 */
@Configuration
public class ConversationServiceClientConfig {

  /** Adds the gateway identity to internal conversation requests. */
  @Bean
  public RequestInterceptor internalRequesterInterceptor() {
    return new RequestInterceptor() {
      @Override
      public void apply(RequestTemplate template) {
        // Add internal requester header
        template.header("X-Internal-Requester", "gateway-realtime");

        // Propagate correlation ID if available
        UserContext.get()
            .ifPresent(
                ctx -> {
                  template.header("X-Correlation-Id", ctx.getCorrelationIdValue());
                });
      }
    };
  }
}
