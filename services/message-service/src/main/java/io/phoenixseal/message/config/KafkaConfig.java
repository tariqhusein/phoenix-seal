package io.phoenixseal.message.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/** Minimal Kafka configuration: declares the {@code message.created.v1} topic on startup. */
@Configuration
public class KafkaConfig {

  /** Creates the {@code message.created.v1} topic with 3 partitions and replication factor 1. */
  @Bean
  public NewTopic messageCreatedTopic() {
    return TopicBuilder.name("message.created.v1").partitions(3).replicas(1).build();
  }
}