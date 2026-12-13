package io.phoenixseal.retention.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.phoenixseal.contracts.message.RetentionRunResult;
import io.phoenixseal.retention.client.MessageServiceClient;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class RetentionRunManagerTest {

  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");

  @Test
  void executeRun_success_callsClientWithScope() {
    MessageServiceClient client = mock(MessageServiceClient.class);
    RetentionRunResult result = new RetentionRunResult();
    result.setDeletedCount(5);
    when(client.runRetention(eq(CONVERSATION_ID), anyString())).thenReturn(result);
    RetentionRunManager manager =
        new RetentionRunManager(client, Executors.newVirtualThreadPerTaskExecutor(), true);

    manager.executeRun("run-1", CONVERSATION_ID, "manual");

    verify(client).runRetention(eq(CONVERSATION_ID), anyString());
  }

  @Test
  void executeRun_clientFailure_isSwallowedAndLogged() {
    MessageServiceClient client = mock(MessageServiceClient.class);
    when(client.runRetention(isNull(), anyString()))
        .thenThrow(new IllegalStateException("down"));
    RetentionRunManager manager =
        new RetentionRunManager(client, Executors.newVirtualThreadPerTaskExecutor(), true);

    assertThatCode(() -> manager.executeRun("run-2", null, "schedule")).doesNotThrowAnyException();

    verify(client).runRetention(isNull(), anyString());
  }

  @Test
  void submitRun_returnsRunIdAndExecutesAsynchronously() throws Exception {
    MessageServiceClient client = mock(MessageServiceClient.class);
    CountDownLatch latch = new CountDownLatch(1);
    when(client.runRetention(eq(CONVERSATION_ID), anyString()))
        .thenAnswer(
            invocation -> {
              latch.countDown();
              return new RetentionRunResult();
            });
    ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    try {
      RetentionRunManager manager = new RetentionRunManager(client, executor, true);

      String runId = manager.submitRun(CONVERSATION_ID, "manual");

      assertThat(runId).isNotBlank();
      assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
    } finally {
      executor.close();
    }
  }

  @Test
  void scheduledRun_whenEnabled_submitsNullScopeRun() throws Exception {
    MessageServiceClient client = mock(MessageServiceClient.class);
    CountDownLatch latch = new CountDownLatch(1);
    when(client.runRetention(isNull(), anyString()))
        .thenAnswer(
            invocation -> {
              latch.countDown();
              return new RetentionRunResult();
            });
    ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    try {
      RetentionRunManager manager = new RetentionRunManager(client, executor, true);

      manager.scheduledRun();

      assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
    } finally {
      executor.close();
    }
  }

  @Test
  void scheduledRun_whenDisabled_doesNothing() {
    MessageServiceClient client = mock(MessageServiceClient.class);
    RetentionRunManager manager =
        new RetentionRunManager(client, Executors.newVirtualThreadPerTaskExecutor(), false);

    manager.scheduledRun();

    verify(client, never()).runRetention(any(), anyString());
  }
}
