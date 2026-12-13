package io.phoenixseal.retention.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import io.phoenixseal.contracts.message.RetentionRunRequest;
import io.phoenixseal.contracts.message.RetentionRunResult;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

class MessageServiceClientTest {

  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");

  @Test
  void runRetention_success_sendsScopedRequestAndReturnsResult() {
    RestClient restClient = mock(RestClient.class);
    ArgumentCaptor<RetentionRunRequest> captor = ArgumentCaptor.forClass(RetentionRunRequest.class);
    RestClient.ResponseSpec responseSpec = stubChain(restClient, captor);
    RetentionRunResult expected = new RetentionRunResult();
    expected.setConversationId(CONVERSATION_ID);
    expected.setDeletedCount(7);
    when(responseSpec.toEntity(RetentionRunResult.class)).thenReturn(ResponseEntity.ok(expected));

    MessageServiceClient client = new MessageServiceClient(restClient, 1L);
    RetentionRunResult result = client.runRetention(CONVERSATION_ID, "corr-1");

    assertThat(result.getDeletedCount()).isEqualTo(7);
    assertThat(captor.getValue().getConversationId()).isEqualTo(CONVERSATION_ID);
  }

  @Test
  void runRetention_transientFailures_retryUntilSuccess() {
    RestClient restClient = mock(RestClient.class);
    RestClient.ResponseSpec responseSpec = stubChain(restClient, null);
    AtomicInteger attempts = new AtomicInteger();
    RetentionRunResult expected = new RetentionRunResult();
    expected.setDeletedCount(2);
    when(responseSpec.toEntity(RetentionRunResult.class))
        .thenAnswer(
            invocation -> {
              if (attempts.incrementAndGet() < 3) {
                throw new ResourceAccessException("connection refused");
              }
              return ResponseEntity.ok(expected);
            });

    MessageServiceClient client = new MessageServiceClient(restClient, 1L);
    RetentionRunResult result = client.runRetention(null, "corr-1");

    assertThat(result.getDeletedCount()).isEqualTo(2);
    assertThat(attempts.get()).isEqualTo(3);
  }

  @Test
  void runRetention_persistentFailure_throwsAfterThreeAttempts() {
    RestClient restClient = mock(RestClient.class);
    RestClient.ResponseSpec responseSpec = stubChain(restClient, null);
    AtomicInteger attempts = new AtomicInteger();
    when(responseSpec.toEntity(RetentionRunResult.class))
        .thenAnswer(
            invocation -> {
              attempts.incrementAndGet();
              throw new ResourceAccessException("connection refused");
            });

    MessageServiceClient client = new MessageServiceClient(restClient, 1L);

    assertThatThrownBy(() -> client.runRetention(null, "corr-1"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("failed after retries");
    assertThat(attempts.get()).isEqualTo(3);
  }

  @Test
  void runRetention_clientError_neverRetries() {
    RestClient restClient = mock(RestClient.class);
    RestClient.ResponseSpec responseSpec = stubChain(restClient, null);
    AtomicInteger attempts = new AtomicInteger();
    when(responseSpec.toEntity(RetentionRunResult.class))
        .thenAnswer(
            invocation -> {
              attempts.incrementAndGet();
              throw HttpClientErrorException.create(
                  HttpStatus.BAD_REQUEST,
                  "Bad Request",
                  HttpHeaders.EMPTY,
                  "bad".getBytes(StandardCharsets.UTF_8),
                  StandardCharsets.UTF_8);
            });

    MessageServiceClient client = new MessageServiceClient(restClient, 1L);

    assertThatThrownBy(() -> client.runRetention(null, "corr-1"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("rejected");
    assertThat(attempts.get()).isEqualTo(1);
  }

  @Test
  void runRetention_partialFailureResult_retriesWholeRunUntilClean() {
    RestClient restClient = mock(RestClient.class);
    RestClient.ResponseSpec responseSpec = stubChain(restClient, null);
    AtomicInteger attempts = new AtomicInteger();
    when(responseSpec.toEntity(RetentionRunResult.class))
        .thenAnswer(
            invocation -> {
              RetentionRunResult result = new RetentionRunResult();
              if (attempts.incrementAndGet() < 3) {
                result.setDeletedCount(1);
                result.setFailedCount(1);
              } else {
                result.setDeletedCount(3);
              }
              return ResponseEntity.ok(result);
            });

    MessageServiceClient client = new MessageServiceClient(restClient, 1L);
    RetentionRunResult result = client.runRetention(null, "corr-1");

    assertThat(result.getDeletedCount()).isEqualTo(3);
    assertThat(result.getFailedCount()).isZero();
    assertThat(attempts.get()).isEqualTo(3);
  }

  @Test
  void runRetention_postsToInternalRunOnConfiguredBaseUri() {
    RestClient.Builder builder =
        RestClient.builder()
            .baseUrl("http://localhost:8084")
            .defaultHeader("X-Internal-Requester", "retention-worker");
    MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    server
        .expect(requestTo("http://localhost:8084/internal/retention/run"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("X-Correlation-ID", "run-123"))
        .andExpect(header("X-Internal-Requester", "retention-worker"))
        .andRespond(
            withSuccess(
                "{\"conversationId\":null,\"deletedCount\":4,\"failedCount\":0}",
                MediaType.APPLICATION_JSON));

    MessageServiceClient client = new MessageServiceClient(builder.build(), 1L);
    RetentionRunResult result = client.runRetention(null, "run-123");

    assertThat(result.getDeletedCount()).isEqualTo(4);
    server.verify();
  }

  @SuppressWarnings("unchecked")
  private RestClient.ResponseSpec stubChain(
      RestClient restClient, ArgumentCaptor<RetentionRunRequest> captor) {
    RestClient.RequestBodyUriSpec uriSpec = mock(RestClient.RequestBodyUriSpec.class);
    RestClient.RequestBodySpec bodySpec = mock(RestClient.RequestBodySpec.class);
    final RestClient.ResponseSpec responseSpec = mock(RestClient.ResponseSpec.class);
    when(restClient.post()).thenReturn(uriSpec);
    when(uriSpec.uri(anyString())).thenReturn(bodySpec);
    when(bodySpec.header(anyString(), anyString())).thenReturn(bodySpec);
    if (captor != null) {
      when(bodySpec.body(captor.capture())).thenReturn(bodySpec);
    } else {
      when(bodySpec.body(any(RetentionRunRequest.class))).thenReturn(bodySpec);
    }
    when(bodySpec.retrieve()).thenReturn(responseSpec);
    return responseSpec;
  }
}
