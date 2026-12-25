package io.phoenixseal.media.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.SetBucketLifecycleArgs;
import io.minio.messages.LifecycleConfiguration;
import java.io.IOException;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.listener.ContainerProperties;

class MediaInfrastructureConfigTest {

  @Test
  void kafkaConfigDeclaresConsumerFactoryWithManualImmediateAck() {
    KafkaConfig config = new KafkaConfig();
    ConsumerFactory<String, String> consumerFactory =
        config.kafkaConsumerFactory("kafka:9092");

    assertThat(consumerFactory.getConfigurationProperties())
        .containsEntry(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "kafka:9092")
        .containsEntry(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class)
        .containsEntry(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class)
        .containsEntry(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

    ConcurrentKafkaListenerContainerFactory<String, String> factory =
        config.kafkaListenerContainerFactory(consumerFactory);
    assertThat(factory.getConsumerFactory()).isSameAs(consumerFactory);
    assertThat(factory.getContainerProperties().getAckMode())
        .isEqualTo(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
  }

  @Test
  void kafkaConfigDeclaresAllRequiredTopics() {
    KafkaConfig config = new KafkaConfig();
    assertTopic(config.messageDeletedTopic(), "message.deleted.v1");
    assertTopic(config.conversationCreatedTopic(), "conversation.created.v1");
    assertTopic(config.conversationParticipantAddedTopic(), "conversation.participant.added.v1");
    assertTopic(
        config.conversationParticipantRemovedTopic(), "conversation.participant.removed.v1");
    assertTopic(config.conversationParticipantLeftTopic(), "conversation.participant.left.v1");
  }

  private static void assertTopic(NewTopic topic, String expectedName) {
    assertThat(topic.name()).isEqualTo(expectedName);
    assertThat(topic.numPartitions()).isEqualTo(3);
    assertThat(topic.replicationFactor()).isEqualTo((short) 1);
  }

  @Test
  void minioBucketInitializerCreatesMissingBucketAndAppliesLifecycle() throws Exception {
    MinioClient minioClient = mock(MinioClient.class);
    when(minioClient.bucketExists(any())).thenReturn(false);
    MinioBucketInitializer initializer =
        new MinioBucketInitializer(minioClient, "phoenixseal-media", 1);

    initializer.run(null);

    verify(minioClient).makeBucket(any(MakeBucketArgs.class));
    ArgumentCaptor<SetBucketLifecycleArgs> captor =
        ArgumentCaptor.forClass(SetBucketLifecycleArgs.class);
    verify(minioClient).setBucketLifecycle(captor.capture());
    assertThat(captor.getValue().bucket()).isEqualTo("phoenixseal-media");
    LifecycleConfiguration lifecycle = captor.getValue().config();
    assertThat(lifecycle.rules()).hasSize(1);
    assertThat(lifecycle.rules().get(0).id()).isEqualTo("expire-abandoned-media");
    assertThat(lifecycle.rules().get(0).filter().prefix()).isEqualTo("media/pending/");
    assertThat(lifecycle.rules().get(0).expiration().days()).isEqualTo(1);
  }

  @Test
  void minioBucketInitializerSkipsCreationWhenBucketExists() throws Exception {
    MinioClient minioClient = mock(MinioClient.class);
    when(minioClient.bucketExists(any())).thenReturn(true);
    MinioBucketInitializer initializer =
        new MinioBucketInitializer(minioClient, "phoenixseal-media", 1);

    initializer.run(null);

    verify(minioClient, never()).makeBucket(any(MakeBucketArgs.class));
    verify(minioClient).setBucketLifecycle(any(SetBucketLifecycleArgs.class));
  }

  @Test
  void minioBucketInitializerSwallowsStorageFailure() throws Exception {
    MinioClient minioClient = mock(MinioClient.class);
    when(minioClient.bucketExists(any())).thenThrow(new IOException("minio down"));
    MinioBucketInitializer initializer =
        new MinioBucketInitializer(minioClient, "phoenixseal-media", 1);

    initializer.run(null);

    verify(minioClient, never()).setBucketLifecycle(any(SetBucketLifecycleArgs.class));
  }

  @Test
  void minioBucketInitializerRetriesAfterStartupFailure() throws Exception {
    MinioClient minioClient = mock(MinioClient.class);
    when(minioClient.bucketExists(any()))
        .thenThrow(new IOException("minio down"))
        .thenReturn(false);
    MinioBucketInitializer initializer =
        new MinioBucketInitializer(minioClient, "phoenixseal-media", 1);

    initializer.run(null);
    initializer.ensureProvisioned();

    verify(minioClient).makeBucket(any(MakeBucketArgs.class));
    verify(minioClient).setBucketLifecycle(any(SetBucketLifecycleArgs.class));
  }
}
