package io.phoenixseal.conversation.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.CommandLineRunner;

/** Unit tests for {@link FlywayConfiguration}. */
class FlywayConfigurationTest {

  @Test
  void flywayMigratorRunsFlywayMigration() throws Exception {
    FlywayConfiguration config = new FlywayConfiguration();
    DataSource dataSource = mock(DataSource.class);
    Flyway flyway = config.flyway(dataSource);

    assertThat(flyway).isNotNull();

    Flyway mockedFlyway = mock(Flyway.class);
    CommandLineRunner runner = config.flywayMigrator(mockedFlyway);
    runner.run();

    verify(mockedFlyway).migrate();
  }
}
