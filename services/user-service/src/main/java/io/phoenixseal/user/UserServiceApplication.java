package io.phoenixseal.user;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** User-service entry point (Phase 0 shell). */
@SpringBootApplication
public class UserServiceApplication {
  /** Starts the user service. */
  public static void main(String[] args) {
    SpringApplication.run(UserServiceApplication.class, args);
  }
}
