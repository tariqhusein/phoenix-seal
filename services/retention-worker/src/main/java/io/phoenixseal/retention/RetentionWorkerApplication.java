package io.phoenixseal.retention;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Retention-worker entry point. Schedules the daily retention run and exposes the ops trigger;
 * all deletion happens inside message-service, which owns the message rows and the outbox. The
 * worker owns no database, so DataSource auto-configuration (pulled in transitively by the
 * shared-config classpath) is excluded rather than pointed at a database it must never use.
 */
@SpringBootApplication(
    scanBasePackages = {"io.phoenixseal.common", "io.phoenixseal.retention"},
    exclude = DataSourceAutoConfiguration.class)
@EnableScheduling
public class RetentionWorkerApplication {

  /** Starts the retention worker. */
  public static void main(String[] args) {
    SpringApplication.run(RetentionWorkerApplication.class, args);
  }
}
