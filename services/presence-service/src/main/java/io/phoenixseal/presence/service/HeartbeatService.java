package io.phoenixseal.presence.service;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.phoenixseal.presence.client.UserServiceClient;
import io.phoenixseal.presence.repository.DeviceHeartbeatRepository;
import io.phoenixseal.presence.web.HeartbeatRequest;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

/** Service for handling device heartbeats. */
@Service
public class HeartbeatService {

  private static final Logger log = LoggerFactory.getLogger(HeartbeatService.class);

  private final DeviceHeartbeatRepository heartbeatRepository;
  private final UserServiceClient userServiceClient;
  private final PresenceDerivationService derivationService;
  private final TransactionalOperator transactionalOperator;
  private final int defaultTtlSeconds;
  private final int maxTtlSeconds;
  private final MeterRegistry meterRegistry;
  private final Timer heartbeatLatencyTimer;
  private final Timer heartbeatProcessingTimer;

  /**
   * Creates the heartbeat service.
   *
   * @param heartbeatRepository repository for device heartbeats
   * @param userServiceClient client used to verify device ownership
   * @param derivationService service that re-derives presence after a heartbeat
   * @param transactionalOperator operator for reactive transactions
   * @param defaultTtlSeconds TTL applied when the request omits one
   * @param maxTtlSeconds largest TTL a request may ask for
   * @param meterRegistry metrics registry
   */
  public HeartbeatService(
      DeviceHeartbeatRepository heartbeatRepository,
      UserServiceClient userServiceClient,
      PresenceDerivationService derivationService,
      TransactionalOperator transactionalOperator,
      @Value("${presence.derivation.ttl-default-seconds:60}") int defaultTtlSeconds,
      @Value("${presence.derivation.ttl-max-seconds:300}") int maxTtlSeconds,
      MeterRegistry meterRegistry) {
    this.heartbeatRepository = heartbeatRepository;
    this.userServiceClient = userServiceClient;
    this.derivationService = derivationService;
    this.transactionalOperator = transactionalOperator;
    this.defaultTtlSeconds = defaultTtlSeconds;
    this.maxTtlSeconds = maxTtlSeconds;
    this.meterRegistry = meterRegistry;
    this.heartbeatLatencyTimer =
        Timer.builder("phoenixseal.presence.heartbeat.latency")
            .description(
                "End-to-end latency from heartbeat request received to processing complete")
            .publishPercentiles(0.5, 0.95, 0.99)
            .register(meterRegistry);
    this.heartbeatProcessingTimer =
        Timer.builder("phoenixseal.presence.heartbeat.processing")
            .description("Heartbeat processing time excluding external calls")
            .publishPercentiles(0.5, 0.95, 0.99)
            .register(meterRegistry);
  }

  /**
   * Processes a device heartbeat. Validates ownership, TTL, upserts heartbeat, and triggers
   * presence derivation.
   *
   * @param deviceId the device ID
   * @param request the heartbeat request with optional TTL
   * @param requesterUserId the authenticated user ID from gateway
   * @return Mono<Void> completing on success, or error with appropriate status
   */
  public Mono<Void> processHeartbeat(
      UUID deviceId, HeartbeatRequest request, String requesterUserId) {
    int ttlSeconds = request.getTtlSecondsOrDefault(defaultTtlSeconds);

    // Validate TTL (bean validation cannot constrain the Optional wrapper)
    if (ttlSeconds < 1 || ttlSeconds > maxTtlSeconds) {
      meterRegistry
          .counter("phoenixseal.presence.heartbeat.errors", "reason", "invalid_ttl")
          .increment();
      return Mono.error(
          new InvalidTtlException("TTL must be between 1 and " + maxTtlSeconds + " seconds"));
    }

    log.debug(
        "Processing heartbeat for device {} from user {} with TTL {}s",
        deviceId,
        requesterUserId,
        ttlSeconds);

    // Start latency measurement
    Timer.Sample latencySample = Timer.start(meterRegistry);
    Timer.Sample processingSample = Timer.start(meterRegistry);

    // Verify device ownership via user-service
    return userServiceClient
        .getDevice(deviceId, requesterUserId)
        .switchIfEmpty(Mono.error(new DeviceNotFoundException("Device not found: " + deviceId)))
        .doOnSuccess(deviceInfo -> {
          // Record time spent on external call (user-service)
          processingSample.stop(heartbeatProcessingTimer);
        })
        .flatMap(
            deviceInfo -> {
              // Check ownership
              if (!deviceInfo.userId().toString().equals(requesterUserId)) {
                log.warn(
                    "User {} attempted heartbeat for device {} owned by {}",
                    requesterUserId,
                    deviceId,
                    deviceInfo.userId());
                meterRegistry
                    .counter("phoenixseal.presence.heartbeat.errors", "reason", "not_owner")
                    .increment();
                return Mono.error(new NotDeviceOwnerException("Device not owned by user"));
              }

              // Upsert heartbeat
              Instant now = Instant.now();
              return heartbeatRepository.upsertHeartbeat(
                  deviceId, deviceInfo.userId(), now, ttlSeconds, now, now);
            })
        .flatMap(
            updated -> {
              if (updated == 0) {
                log.warn("Heartbeat upsert returned 0 rows for device {}", deviceId);
              }
              // Trigger immediate presence derivation for fast ONLINE detection
              return derivationService.derivePresenceForUser(UUID.fromString(requesterUserId));
            })
        .as(transactionalOperator::transactional)
        .doOnSuccess(
            v -> {
              latencySample.stop(heartbeatLatencyTimer);
              meterRegistry
                  .counter("phoenixseal.presence.heartbeat.requests", "status", "success")
                  .increment();
            })
        .doOnError(
            e -> {
              latencySample.stop(heartbeatLatencyTimer);
              String errorReason = "unknown";
              if (e instanceof InvalidTtlException) {
                errorReason = "invalid_ttl";
              } else if (e instanceof DeviceNotFoundException) {
                errorReason = "device_not_found";
              } else if (e instanceof NotDeviceOwnerException) {
                errorReason = "not_owner";
              }
              meterRegistry
                  .counter("phoenixseal.presence.heartbeat.errors", "reason", errorReason)
                  .increment();
              meterRegistry
                  .counter("phoenixseal.presence.heartbeat.requests", "status", "error")
                  .increment();
            });
  }

  /** Exception for invalid TTL values. */
  public static class InvalidTtlException extends RuntimeException {
    /**
     * Creates the exception.
     *
     * @param message the detail message
     */
    public InvalidTtlException(String message) {
      super(message);
    }
  }

  /** Exception for device not found. */
  public static class DeviceNotFoundException extends RuntimeException {
    /**
     * Creates the exception.
     *
     * @param message the detail message
     */
    public DeviceNotFoundException(String message) {
      super(message);
    }
  }

  /** Exception for device not owned by requester. */
  public static class NotDeviceOwnerException extends RuntimeException {
    /**
     * Creates the exception.
     *
     * @param message the detail message
     */
    public NotDeviceOwnerException(String message) {
      super(message);
    }
  }
}
