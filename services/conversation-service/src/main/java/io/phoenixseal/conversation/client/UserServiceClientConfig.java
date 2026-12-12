package io.phoenixseal.conversation.client;

import feign.Logger;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Configuration for UserServiceClient Feign client.
 */
@Configuration
public class UserServiceClientConfig {

  @Value("${user-service.timeout:5000}")
  private int timeoutMs;

  /**
   * Request interceptor to propagate headers from the incoming request.
   */
  @Bean
  public RequestInterceptor requestInterceptor() {
    return new RequestInterceptor() {
      @Override
      public void apply(RequestTemplate template) {
        ServletRequestAttributes attributes =
            (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
          var request = attributes.getRequest();
          // Propagate X-User-Id header
          String userId = request.getHeader("X-User-Id");
          if (userId != null) {
            template.header("X-User-Id", userId);
          }
          // Propagate X-Correlation-Id header
          String correlationId = request.getHeader("X-Correlation-Id");
          if (correlationId != null) {
            template.header("X-Correlation-Id", correlationId);
          }
          // Propagate Idempotency-Key header
          String idempotencyKey = request.getHeader("Idempotency-Key");
          if (idempotencyKey != null) {
            template.header("Idempotency-Key", idempotencyKey);
          }
        }
      }
    };
  }

  /**
   * Feign logger level for debugging.
   */
  @Bean
  Logger.Level feignLoggerLevel() {
    return Logger.Level.BASIC;
  }
}