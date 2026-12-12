package io.phoenixseal.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * API gateway entry point: routing, Keycloak JWT validation, identity propagation,
 * and correlation IDs.
 */
@SpringBootApplication(scanBasePackages = {"io.phoenixseal.gateway"})
public class GatewayApplication {
  /**
   * Starts the gateway.
   */
  public static void main(String[] args) {
    SpringApplication.run(GatewayApplication.class, args);
  }
}
