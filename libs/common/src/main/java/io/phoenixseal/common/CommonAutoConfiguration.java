package io.phoenixseal.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.common.web.CorrelationIdOncePerRequestFilter;
import io.phoenixseal.common.web.ReactiveRequestLoggingFilter;
import io.phoenixseal.common.web.RequestLoggingFilter;
import io.phoenixseal.common.web.UserContextHandlerInterceptor;
import io.phoenixseal.common.web.UserContextWebFilter;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Autoconfiguration for common PhoenixSeal infrastructure.
 * <ul>
 *   <li>Registers {@link UserContextWebFilter} for WebFlux applications</li>
 *   <li>Registers {@link ReactiveRequestLoggingFilter} for WebFlux applications</li>
 *   <li>Registers {@link UserContextHandlerInterceptor} for Spring MVC applications</li>
 *   <li>Registers {@link CorrelationIdOncePerRequestFilter} for servlet applications</li>
 *   <li>Registers {@link RequestLoggingFilter} for servlet applications</li>
 *   <li>Provides a Jackson 2 {@link ObjectMapper} bean (Spring Boot 4 only autoconfigures
 *       Jackson 3, but the services serialize with Jackson 2)</li>
 * </ul>
 */
@AutoConfiguration
public class CommonAutoConfiguration {

  /**
   * Jackson 2 mapper for services that inject {@code com.fasterxml.jackson.databind.ObjectMapper}.
   * Spring Boot 4 autoconfigures Jackson 3 instead, so the Jackson 2 bean is defined here. A
   * service-defined bean (for example the gateway's) always wins.
   */
  @Configuration
  @ConditionalOnClass(name = "com.fasterxml.jackson.databind.ObjectMapper")
  static class Jackson2Config {

    /**
     * Creates the shared Jackson 2 mapper, backing off when the application defines its own.
     *
     * @return a Jackson 2 ObjectMapper with classpath modules registered
     */
    @Bean
    @ConditionalOnMissingBean
    public ObjectMapper objectMapper() {
      return new ObjectMapper().findAndRegisterModules();
    }
  }

  @Configuration
  @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
  @ConditionalOnClass(name = "org.springframework.web.reactive.config.WebFluxConfigurer")
  static class WebFluxConfig {

    @Bean
    public UserContextWebFilter userContextWebFilter() {
      return new UserContextWebFilter();
    }

    @Bean
    public ReactiveRequestLoggingFilter reactiveRequestLoggingFilter() {
      return new ReactiveRequestLoggingFilter();
    }
  }

  @Configuration
  @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
  @ConditionalOnClass(name = "org.springframework.web.servlet.config.annotation.WebMvcConfigurer")
  static class WebMvcConfig implements WebMvcConfigurer {

    @Bean
    public UserContextHandlerInterceptor userContextHandlerInterceptor() {
      return new UserContextHandlerInterceptor();
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
      registry
        .addInterceptor(userContextHandlerInterceptor())
        .order(Ordered.HIGHEST_PRECEDENCE + 50)
          .addPathPatterns("/**");
    }
  }

  @Configuration
  @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
  static class ServletFilterConfig {

    @Bean
    public FilterRegistrationBean<CorrelationIdOncePerRequestFilter> correlationIdFilter() {
      FilterRegistrationBean<CorrelationIdOncePerRequestFilter> registration =
          new FilterRegistrationBean<>();
      registration.setFilter(new CorrelationIdOncePerRequestFilter());
      registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
      registration.addUrlPatterns("/*");
      return registration;
    }

    @Bean
    public FilterRegistrationBean<RequestLoggingFilter> requestLoggingFilter() {
      FilterRegistrationBean<RequestLoggingFilter> registration = new FilterRegistrationBean<>();
      registration.setFilter(new RequestLoggingFilter());
      registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 20);
      registration.addUrlPatterns("/*");
      return registration;
    }
  }
}
