package io.phoenixseal.media.config;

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
 * Kafka configuration declaring the media service's topics and the listener container factory used
 * by its membership and deletion-linkage listeners.
 */
@Configuration
public class KafkaConfig {

  /**
   * Creates the consumer factory for listener containers. Earliest offset reset replays events a
   * fresh consumer group missed; every listener is idempotent.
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
   * Creates the listener container factory used by the media listeners with manual immediate
   * acknowledgment.
   *
   * @param consumerFactory the consumer factory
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

  /** Creates the {@code message.deleted.v1} topic with 3 partitions and replication factor 1. */
  @Bean
  public NewTopic messageDeletedTopic() {
    return TopicBuilder.name("message.deleted.v1").partitions(3).replicas(1).build();
  }

  /**
   * Creates the {@code conversation.created.v1} topic with 3 partitions and replication factor 1.
   */
  @Bean
  public NewTopic conversationCreatedTopic() {
    return TopicBuilder.name("conversation.created.v1").partitions(3).replicas(1).build();
  }

  /**
   * Creates the {@code conversation.participant.added.v1} topic with 3 partitions and replication
   * factor 1.
   */
  @Bean
  public NewTopic conversationParticipantAddedTopic() {
    return TopicBuilder.name("conversation.participant.added.v1")
        .partitions(3)
        .replicas(1)
        .build();
  }

  /**
   * Creates the {@code conversation.participant.removed.v1} topic with 3 partitions and
   * replication factor 1.
   */
  @Bean
  public NewTopic conversationParticipantRemovedTopic() {
    return TopicBuilder.name("conversation.participant.removed.v1")
        .partitions(3)
        .replicas(1)
        .build();
  }

  /**
   * Creates the {@code conversation.participant.left.v1} topic with 3 partitions and replication
   * factor 1.
   */
  @Bean
  public NewTopic conversationParticipantLeftTopic() {
    return TopicBuilder.name("conversation.participant.left.v1")
        .partitions(3)
        .replicas(1)
        .build();
  }
}
