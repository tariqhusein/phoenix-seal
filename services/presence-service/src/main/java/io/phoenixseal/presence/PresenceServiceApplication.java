package io.phoenixseal.presence;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Presence-service entry point (Phase 0 shell). */
@SpringBootApplication
public class PresenceServiceApplication {
  /** Starts the presence service. */
  public static void main(String[] args) {
    SpringApplication.run(PresenceServiceApplication.class, args);
  }
}
