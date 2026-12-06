package io.phoenixseal.message.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Unit tests for {@link KafkaConfig}. */
class KafkaConfigTest {

  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner().withUserConfiguration(KafkaConfig.class);

  @Test
  void messageCreatedTopicBeanIsRegistered() {
    contextRunner.run(
        context -> {
          assertThat(context).hasSingleBean(NewTopic.class);
          NewTopic topic = context.getBean(NewTopic.class);
          assertThat(topic.name()).isEqualTo("message.created.v1");
          assertThat(topic.numPartitions()).isEqualTo(3);
          assertThat(topic.replicationFactor()).isEqualTo((short) 1);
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