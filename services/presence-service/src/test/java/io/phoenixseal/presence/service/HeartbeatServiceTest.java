package io.phoenixseal.presence.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.phoenixseal.presence.client.UserServiceClient;
import io.phoenixseal.presence.client.dto.DeviceInfo;
import io.phoenixseal.presence.repository.DeviceHeartbeatRepository;
import io.phoenixseal.presence.web.HeartbeatRequest;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

@ExtendWith(MockitoExtension.class)
class HeartbeatServiceTest {

  @Mock DeviceHeartbeatRepository heartbeatRepository;

  @Mock UserServiceClient userServiceClient;

  @Mock PresenceDerivationService derivationService;

  @Mock TransactionalOperator transactionalOperator;

  HeartbeatService heartbeatService;

  UUID deviceId;
  UUID userId;
  String requesterUserId;
  MeterRegistry meterRegistry;

  @BeforeEach
  void setUp() {
    deviceId = UUID.randomUUID();
    userId = UUID.randomUUID();
    requesterUserId = userId.toString();
    meterRegistry = new SimpleMeterRegistry();

    heartbeatService =
        new HeartbeatService(
            heartbeatRepository,
            userServiceClient,
            derivationService,
            transactionalOperator,
            60, // defaultTtlSeconds
            300, // maxTtlSeconds
            meterRegistry
            );

    // Mock transactional operator to just execute the inner mono (lenient to avoid
    // UnnecessaryStubbing)
    @SuppressWarnings("unchecked")
    var monoTransactional =
        (java.util.function.Function<
                reactor.core.publisher.Mono<?>, reactor.core.publisher.Mono<?>>)
            mono -> mono;
    lenient()
        .when(transactionalOperator.transactional(any(reactor.core.publisher.Mono.class)))
        .thenAnswer(inv -> monoTransactional.apply(inv.getArgument(0)));
  }

  @Test
  void processHeartbeat_success_newDevice() {
    DeviceInfo deviceInfo = new DeviceInfo(deviceId, userId);
    when(userServiceClient.getDevice(deviceId, requesterUserId)).thenReturn(Mono.just(deviceInfo));

    when(heartbeatRepository.upsertHeartbeat(
            eq(deviceId),
            eq(userId),
            any(Instant.class),
            eq(60),
            any(Instant.class),
            any(Instant.class)))
        .thenReturn(Mono.just(1));

    when(derivationService.derivePresenceForUser(userId)).thenReturn(Mono.empty());

    HeartbeatRequest request = new HeartbeatRequest(java.util.Optional.empty());

    StepVerifier.create(heartbeatService.processHeartbeat(deviceId, request, requesterUserId))
        .verifyComplete();
  }

  @Test
  void processHeartbeat_success_withCustomTtl() {
    DeviceInfo deviceInfo = new DeviceInfo(deviceId, userId);
    when(userServiceClient.getDevice(deviceId, requesterUserId)).thenReturn(Mono.just(deviceInfo));

    when(heartbeatRepository.upsertHeartbeat(
            eq(deviceId),
            eq(userId),
            any(Instant.class),
            eq(120),
            any(Instant.class),
            any(Instant.class)))
        .thenReturn(Mono.just(1));

    when(derivationService.derivePresenceForUser(userId)).thenReturn(Mono.empty());

    HeartbeatRequest request = new HeartbeatRequest(java.util.Optional.of(120));

    StepVerifier.create(heartbeatService.processHeartbeat(deviceId, request, requesterUserId))
        .verifyComplete();
  }

  @Test
  void processHeartbeat_invalidTtl_exceedsMax() {
    HeartbeatRequest request = new HeartbeatRequest(java.util.Optional.of(301));

    StepVerifier.create(heartbeatService.processHeartbeat(deviceId, request, requesterUserId))
        .expectError(HeartbeatService.InvalidTtlException.class)
        .verify();
  }

  @Test
  void processHeartbeat_deviceNotFound() {
    when(userServiceClient.getDevice(deviceId, requesterUserId)).thenReturn(Mono.empty());

    HeartbeatRequest request = new HeartbeatRequest(java.util.Optional.empty());

    StepVerifier.create(heartbeatService.processHeartbeat(deviceId, request, requesterUserId))
        .expectError(HeartbeatService.DeviceNotFoundException.class)
        .verify();
  }

  @Test
  void processHeartbeat_notDeviceOwner() {
    UUID otherUserId = UUID.randomUUID();
    DeviceInfo deviceInfo = new DeviceInfo(deviceId, otherUserId);
    when(userServiceClient.getDevice(deviceId, requesterUserId)).thenReturn(Mono.just(deviceInfo));

    HeartbeatRequest request = new HeartbeatRequest(java.util.Optional.empty());

    StepVerifier.create(heartbeatService.processHeartbeat(deviceId, request, requesterUserId))
        .expectError(HeartbeatService.NotDeviceOwnerException.class)
        .verify();
  }
}
