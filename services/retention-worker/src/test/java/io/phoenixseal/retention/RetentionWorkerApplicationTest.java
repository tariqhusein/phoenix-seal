package io.phoenixseal.retention;

import static org.assertj.core.api.Assertions.assertThat;

import io.phoenixseal.retention.web.AdminRetentionController;
import java.util.concurrent.ExecutorService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.client.RestClient;

@SpringBootTest(properties = "phoenixseal.retention.scheduling-enabled=false")
class RetentionWorkerApplicationTest {

  @Autowired private AdminRetentionController controller;

  @Autowired private RestClient messageServiceRestClient;

  @Autowired private ExecutorService retentionExecutor;

  @Test
  void contextLoadsWithWorkerBeans() {
    assertThat(controller).isNotNull();
    assertThat(messageServiceRestClient).isNotNull();
    assertThat(retentionExecutor).isNotNull();
  }
}
