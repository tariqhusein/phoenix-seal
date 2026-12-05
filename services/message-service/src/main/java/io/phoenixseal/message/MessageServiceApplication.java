package io.phoenixseal.message;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Message-service entry point: send, idempotency, and paged history. */
@SpringBootApplication(scanBasePackages = {"io.phoenixseal.common", "io.phoenixseal.message"})
public class MessageServiceApplication {
  /** Starts the message service. */
  public static void main(String[] args) {
    SpringApplication.run(MessageServiceApplication.class, args);
  }
}
