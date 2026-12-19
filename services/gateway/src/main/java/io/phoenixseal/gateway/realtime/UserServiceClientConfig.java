package io.phoenixseal.gateway.realtime;

import feign.RequestInterceptor;
import feign.RequestTemplate;
import io.phoenixseal.common.security.UserContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Feign configuration for user-service client. Propagates correlation ID. */
@Configuration
public class UserServiceClientConfig {

  /** Adds correlation and requester headers to internal user requests. */
  @Bean
  public RequestInterceptor correlationIdInterceptor() {
    return new RequestInterceptor() {
      @Override
      public void apply(RequestTemplate template) {
        UserContext.get()
            .ifPresent(
                ctx -> {
                  template.header("X-Correlation-Id", ctx.getCorrelationIdValue());
                });
        if (!template.headers().containsKey("X-Internal-Requester")) {
          template.header("X-Internal-Requester", "gateway-realtime");
        }
      }
    };
  }
}
