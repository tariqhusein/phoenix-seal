package io.phoenixseal.message.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;

/** Unit tests for {@link KafkaConfig}. */
class KafkaConfigTest {

  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner().withUserConfiguration(KafkaConfig.class);

  @Test
  void messageCreatedTopicBeanIsRegistered() {
    contextRunner.run(
        context -> {
          assertThat(context.getBeansOfType(NewTopic.class).values())
              .extracting(NewTopic::name)
              .containsExactlyInAnyOrder(
                  "message.created.v1", "message.deleted.v1", "message.status.v1");
        });
  }

  @Test
  void messageDeletedTopicBeanHasCorrectConfiguration() {
    contextRunner.run(
        context -> {
          NewTopic topic = context.getBean("messageDeletedTopic", NewTopic.class);
          assertThat(topic.name()).isEqualTo("message.deleted.v1");
          assertThat(topic.numPartitions()).isEqualTo(3);
          assertThat(topic.replicationFactor()).isEqualTo((short) 1);
        });
  }

  @Test
  void kafkaListenerContainerFactoryBeanIsRegistered() {
    contextRunner.run(
        context -> {
          assertThat(context).hasSingleBean(ConcurrentKafkaListenerContainerFactory.class);
          assertThat(context.getBean("kafkaListenerContainerFactory")).isNotNull();
        });
  }

  @Test
  void messageCreatedTopicBeanHasCorrectConfiguration() {
    contextRunner.run(
        context -> {
          NewTopic topic = context.getBean("messageCreatedTopic", NewTopic.class);
          assertThat(topic.name()).isEqualTo("message.created.v1");
          assertThat(topic.numPartitions()).isEqualTo(3);
          assertThat(topic.replicationFactor()).isEqualTo((short) 1);
          assertThat(topic.configs()).isNullOrEmpty();
        });
  }
}