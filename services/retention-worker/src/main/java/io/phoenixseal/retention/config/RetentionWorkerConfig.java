package io.phoenixseal.retention.config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** HTTP client and executor wiring for the stateless retention worker. */
@Configuration
public class RetentionWorkerConfig {

  /**
   * Builds the client used to trigger retention runs inside message-service.
   *
   * @param baseUri the message-service base URI
   * @return a REST client rooted at the message-service base URI
   */
  @Bean
  RestClient messageServiceRestClient(
      @Value("${phoenixseal.retention.message-service-uri:http://localhost:8084}") String baseUri) {
    java.net.http.HttpClient httpClient =
        java.net.http.HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(5))
            .build();
    JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
    requestFactory.setReadTimeout(java.time.Duration.ofSeconds(120));
    return RestClient.builder()
        .baseUrl(baseUri)
        .requestFactory(requestFactory)
        .defaultHeader("X-Internal-Requester", "retention-worker")
        .build();
  }

  /**
   * Executor for asynchronous manual runs. Virtual threads suit the blocking HTTP calls.
   *
   * @return the shared retention run executor
   */
  @Bean(destroyMethod = "close")
  ExecutorService retentionExecutor() {
    return Executors.newVirtualThreadPerTaskExecutor();
  }
}
