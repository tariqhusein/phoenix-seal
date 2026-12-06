package io.phoenixseal.retention;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Retention-worker entry point (Phase 0 shell). */
@SpringBootApplication
public class RetentionWorkerApplication {
  /** Starts the retention worker. */
  public static void main(String[] args) {
    SpringApplication.run(RetentionWorkerApplication.class, args);
  }
}
