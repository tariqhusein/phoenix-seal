package io.phoenixseal.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Basic test for CommonAutoConfiguration.
 * Verifies the autoconfiguration class can be loaded without errors.
 */
class CommonAutoConfigurationTest {

  @Test
  void autoConfigurationCanBeLoaded() {
    ApplicationContextRunner contextRunner = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(CommonAutoConfiguration.class));

    contextRunner.run(context -> {
      assertThat(context).hasNotFailed();
    });
  }
}
