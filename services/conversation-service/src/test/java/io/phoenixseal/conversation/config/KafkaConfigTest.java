package io.phoenixseal.conversation.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

/** Unit tests for {@link KafkaConfig}. */
class KafkaConfigTest {

  @Test
  void producerFactoryAndTemplateUseConfiguredBootstrapServers() {
    KafkaConfig config = new KafkaConfig();

    ProducerFactory<String, String> producerFactory = config.producerFactory("kafka:9092");
    KafkaTemplate<String, String> template = config.kafkaTemplate(producerFactory);

    assertThat(template).isNotNull();
    assertThat(producerFactory.getConfigurationProperties())
        .containsEntry(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "kafka:9092")
        .containsEntry(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class)
        .containsEntry(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class)
        .containsEntry(ProducerConfig.ACKS_CONFIG, "all")
        .containsEntry(ProducerConfig.RETRIES_CONFIG, 3)
        .containsEntry(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
  }
}
