package io.phoenixseal.presence.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.r2dbc.spi.ConnectionFactory;
import io.r2dbc.spi.ConnectionFactoryMetadata;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.r2dbc.connection.init.ConnectionFactoryInitializer;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;

class PresenceServiceConfigTest {

  PresenceServiceConfig config = new PresenceServiceConfig();

  ConnectionFactory connectionFactory = mock(ConnectionFactory.class);

  @BeforeEach
  void stubConnectionFactoryMetadata() {
    ConnectionFactoryMetadata metadata = mock(ConnectionFactoryMetadata.class);
    org.mockito.Mockito.lenient().when(metadata.getName()).thenReturn("postgresql");
    org.mockito.Mockito.lenient().when(connectionFactory.getMetadata()).thenReturn(metadata);
  }

  @Test
  void transactionalOperatorIsCreated() {
    assertThat(config.transactionalOperator(connectionFactory))
        .isInstanceOf(TransactionalOperator.class);
  }

  @Test
  void schemaInitializerIsCreated() {
    ConnectionFactoryInitializer initializer =
        config.connectionFactoryInitializer(connectionFactory);

    assertThat(initializer).isNotNull();
  }

  @Test
  void databaseClientIsCreated() {
    assertThat(config.databaseClient(connectionFactory)).isInstanceOf(DatabaseClient.class);
  }

  @Test
  void kafkaProducerFactoryAndTemplateAreCreated() {
    ProducerFactory<String, String> producerFactory = config.producerFactory("localhost:9092");
    assertThat(producerFactory).isNotNull();

    KafkaTemplate<String, String> template = config.kafkaTemplate(producerFactory);
    assertThat(template.getProducerFactory()).isSameAs(producerFactory);
  }
}
