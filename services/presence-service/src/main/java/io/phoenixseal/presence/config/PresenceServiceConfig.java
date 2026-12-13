package io.phoenixseal.presence.config;

import io.r2dbc.spi.ConnectionFactory;
import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.r2dbc.connection.init.ConnectionFactoryInitializer;
import org.springframework.r2dbc.connection.init.ResourceDatabasePopulator;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;

/** Configuration for presence-service. */
@Configuration
public class PresenceServiceConfig {

  /** Creates a TransactionalOperator for reactive transactions. */
  @Bean
  public TransactionalOperator transactionalOperator(ConnectionFactory connectionFactory) {
    return TransactionalOperator.create(
        new org.springframework.r2dbc.connection.R2dbcTransactionManager(connectionFactory));
  }

  /**
   * Initializes the database schema using Flyway (via Spring Boot auto-configuration). This bean
   * ensures the schema is created on startup.
   */
  @Bean
  public ConnectionFactoryInitializer connectionFactoryInitializer(
      ConnectionFactory connectionFactory) {
    ConnectionFactoryInitializer initializer = new ConnectionFactoryInitializer();
    initializer.setConnectionFactory(connectionFactory);
    initializer.setDatabasePopulator(
        new ResourceDatabasePopulator(
            new ClassPathResource("db/migration/V1__create_presence_tables.sql")));
    return initializer;
  }

  /** DatabaseClient for custom queries if needed. */
  @Bean
  public DatabaseClient databaseClient(ConnectionFactory connectionFactory) {
    return DatabaseClient.create(connectionFactory);
  }

  /** Kafka producer factory for outbox relay. */
  @Bean
  public ProducerFactory<String, String> producerFactory(
      @org.springframework.beans.factory.annotation.Value("${spring.kafka.bootstrap-servers}")
          String bootstrapServers) {
    Map<String, Object> props = new HashMap<>();
    props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
    props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
    props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
    return new DefaultKafkaProducerFactory<>(props);
  }

  /** Kafka template for publishing events. */
  @Bean
  public KafkaTemplate<String, String> kafkaTemplate(
      ProducerFactory<String, String> producerFactory) {
    return new KafkaTemplate<>(producerFactory);
  }
}
