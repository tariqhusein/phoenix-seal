package io.phoenixseal.media.service.config;

import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Runs the media_db Flyway migrations on startup. */
@Configuration
public class FlywayConfiguration {
  @Bean
  Flyway flyway(DataSource dataSource) {
    return Flyway.configure()
        .dataSource(dataSource)
        .locations("classpath:db/migration")
        .load();
  }

  @Bean
  CommandLineRunner flywayMigrator(Flyway flyway) {
    return args -> flyway.migrate();
  }
}