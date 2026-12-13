package io.phoenixseal.message.config;

import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.listener.ContainerProperties;

/**
 * Minimal Kafka configuration: declares this service's topics on startup and the listener
 * container factory the {@code @KafkaListener} endpoints reference. Boot 4 does not register a
 * default factory bean under that name, so without this bean listener registration fails (or,
 * without {@code @EnableKafka}, listeners are silently inert).
 */
@Configuration
public class KafkaConfig {

  /**
   * Creates the consumer factory for the listener containers. Boot 4 does not register one by
   * default in this service's configuration, so listeners would have nothing to consume with.
   * Earliest offset reset makes a fresh consumer group replay rather than skip events produced
   * before it joined; both listeners are idempotent.
   *
   * @param bootstrapServers the Kafka bootstrap servers
   * @return the consumer factory
   */
  @Bean
  public ConsumerFactory<String, String> kafkaConsumerFactory(
      @Value("${spring.kafka.bootstrap-servers:localhost:9092}") String bootstrapServers) {
    Map<String, Object> props = new HashMap<>();
    props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
    props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    return new DefaultKafkaConsumerFactory<>(props);
  }

  /**
   * Creates the listener container factory used by fanout and retention-projection listeners.
   * Manual immediate ack matches their {@code Acknowledgment} parameters.
   *
   * @param consumerFactory the consumer factory defined above
   * @return the listener container factory
   */
  @Bean("kafkaListenerContainerFactory")
  public ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(
      ConsumerFactory<String, String> consumerFactory) {
    ConcurrentKafkaListenerContainerFactory<String, String> factory =
        new ConcurrentKafkaListenerContainerFactory<>();
    factory.setConsumerFactory(consumerFactory);
    factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
    return factory;
  }

  /** Creates the {@code message.created.v1} topic with 3 partitions and replication factor 1. */
  @Bean
  public NewTopic messageCreatedTopic() {
    return TopicBuilder.name("message.created.v1").partitions(3).replicas(1).build();
  }

  /** Creates the {@code message.deleted.v1} topic with 3 partitions and replication factor 1. */
  @Bean
  public NewTopic messageDeletedTopic() {
    return TopicBuilder.name("message.deleted.v1").partitions(3).replicas(1).build();
  }

  /** Creates the {@code message.status.v1} topic with 3 partitions and replication factor 1. */
  @Bean
  public NewTopic messageStatusTopic() {
    return TopicBuilder.name("message.status.v1").partitions(3).replicas(1).build();
  }
}
