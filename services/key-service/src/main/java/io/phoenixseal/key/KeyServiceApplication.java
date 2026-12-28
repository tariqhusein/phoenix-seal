package io.phoenixseal.key;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;

/** Key-service entry point: public key material storage and retrieval. */
@SpringBootApplication
@ComponentScan(basePackages = {"io.phoenixseal.common", "io.phoenixseal.key"})
public class KeyServiceApplication {
  /** Starts the key service. */
  public static void main(String[] args) {
    SpringApplication.run(KeyServiceApplication.class, args);
  }
}
