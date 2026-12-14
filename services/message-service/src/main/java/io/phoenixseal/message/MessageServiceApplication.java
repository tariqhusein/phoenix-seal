package io.phoenixseal.message;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Message-service entry point: send, idempotency, and paged history. Scheduling is enabled so
 * the outbox relay actually publishes staged rows, and Kafka listener processing is enabled so
 * {@code @KafkaListener} endpoints (fanout, retention projection) are ever invoked; without
 * them both annotations are inert and no event is published or consumed.
 */
@SpringBootApplication(scanBasePackages = {"io.phoenixseal.common", "io.phoenixseal.message"})
@EnableScheduling
@EnableKafka
public class MessageServiceApplication {
  /** Starts the message service. */
  public static void main(String[] args) {
    SpringApplication.run(MessageServiceApplication.class, args);
  }
}
