package io.phoenixseal.user.config;

import io.r2dbc.spi.ConnectionFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.connection.init.ConnectionFactoryInitializer;
import org.springframework.r2dbc.connection.init.ResourceDatabasePopulator;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;

/** Configuration for user-service. */
@Configuration
public class UserServiceConfig {

  /** Creates a TransactionalOperator for reactive transactions. */
  @Bean
  public TransactionalOperator transactionalOperator(ConnectionFactory connectionFactory) {
    return TransactionalOperator.create(new R2dbcTransactionManager(connectionFactory));
  }

  /** Applies the initial schema migration on startup. */
  @Bean
  public ConnectionFactoryInitializer connectionFactoryInitializer(
      ConnectionFactory connectionFactory) {
    ConnectionFactoryInitializer initializer = new ConnectionFactoryInitializer();
    initializer.setConnectionFactory(connectionFactory);
    initializer.setDatabasePopulator(
        new ResourceDatabasePopulator(
            new ClassPathResource("db/migration/V1__create_user_tables.sql"),
            new ClassPathResource("db/migration/V2__allow_declined_contact_status.sql")));
    return initializer;
  }

  /** DatabaseClient for custom queries if needed. */
  @Bean
  public DatabaseClient databaseClient(ConnectionFactory connectionFactory) {
    return DatabaseClient.create(connectionFactory);
  }
}
