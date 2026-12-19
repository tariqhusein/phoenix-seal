package io.phoenixseal.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * API gateway entry point: routing, Keycloak JWT validation, identity propagation, correlation IDs,
 * and realtime WebSocket push.
 */
@SpringBootApplication(scanBasePackages = {"io.phoenixseal.gateway"})
@EnableKafka
@EnableScheduling
@EnableFeignClients(basePackages = "io.phoenixseal.gateway.realtime")
public class GatewayApplication {
  /** Starts the gateway. */
  public static void main(String[] args) {
    SpringApplication.run(GatewayApplication.class, args);
  }
}
