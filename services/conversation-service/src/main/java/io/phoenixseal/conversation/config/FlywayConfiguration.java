package io.phoenixseal.conversation.config;

import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Runs the conversation_db Flyway migrations on startup.
 *
 * <p>Spring Boot 4 no longer ships a Flyway auto-configuration, so the migration is wired
 * explicitly, matching the pattern used by key-service, message-service, and media-service.
 * Without this bean Hibernate's {@code ddl-auto: validate} fails because the schema is never
 * created.
 */
@Configuration
public class FlywayConfiguration {

  /** Loads the Flyway instance bound to the service's DataSource. */
  @Bean
  Flyway flyway(DataSource dataSource) {
    return Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load();
  }

  /** Applies pending migrations before the service starts accepting traffic. */
  @Bean
  CommandLineRunner flywayMigrator(Flyway flyway) {
    return args -> flyway.migrate();
  }
}
