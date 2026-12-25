package io.phoenixseal.media;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.kafka.annotation.EnableKafka;

/**
 * Media-service entry point. Kafka listeners are enabled so deletion-linkage and membership
 * projection events are consumed; without {@code @EnableKafka} those listeners stay inert.
 */
@SpringBootApplication(scanBasePackages = {"io.phoenixseal.common", "io.phoenixseal.media"})
@EnableKafka
public class MediaServiceApplication {

  /** Starts the media service. */
  public static void main(String[] args) {
    SpringApplication.run(MediaServiceApplication.class, args);
  }
}
