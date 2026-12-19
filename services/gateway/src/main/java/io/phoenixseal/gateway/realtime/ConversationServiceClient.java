package io.phoenixseal.gateway.realtime;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import io.github.resilience4j.timelimiter.annotation.TimeLimiter;
import java.util.List;
import java.util.UUID;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;

/** Feign client for calling conversation-service internal APIs. */
@FeignClient(
    name = "conversation-service",
    url = "${phoenixseal.routes.conversation-service-uri:http://localhost:8083}",
    configuration = ConversationServiceClientConfig.class)
public interface ConversationServiceClient {

  /**
   * Gets participant user IDs for a conversation. Internal endpoint - requires X-Internal-Requester
   * header.
   *
   * @param conversationId the conversation ID
   * @param requester the internal requester identifier
   * @return list of participant user IDs
   */
  @GetMapping("/internal/conversations/{conversationId}/participants")
  @CircuitBreaker(name = "conversationService")
  @Retry(name = "conversationService")
  @TimeLimiter(name = "conversationService")
  ResponseEntity<List<String>> getParticipantIds(
      @PathVariable("conversationId") UUID conversationId,
      @RequestHeader("X-Internal-Requester") String requester);
}
