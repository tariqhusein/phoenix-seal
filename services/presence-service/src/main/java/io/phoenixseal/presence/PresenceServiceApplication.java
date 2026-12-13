package io.phoenixseal.presence;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Presence-service entry point. Enables scheduling for presence derivation and outbox relay. */
@SpringBootApplication
@EnableScheduling
public class PresenceServiceApplication {

  /** Starts the presence service. */
  public static void main(String[] args) {
    SpringApplication.run(PresenceServiceApplication.class, args);
  }
}
