package io.phoenixseal.common;

import io.phoenixseal.common.web.CorrelationIdOncePerRequestFilter;
import io.phoenixseal.common.web.UserContextHandlerInterceptor;
import io.phoenixseal.common.web.UserContextWebFilter;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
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
 *   <li>Registers {@link UserContextHandlerInterceptor} for Spring MVC applications</li>
 *   <li>Registers {@link CorrelationIdOncePerRequestFilter} for servlet applications</li>
 * </ul>
 */
@AutoConfiguration
public class CommonAutoConfiguration {

  @Configuration
  @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
  @ConditionalOnClass(name = "org.springframework.web.reactive.config.WebFluxConfigurer")
  static class WebFluxConfig {

    @Bean
    public UserContextWebFilter userContextWebFilter() {
      return new UserContextWebFilter();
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
  }
}
