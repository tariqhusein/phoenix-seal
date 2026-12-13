package io.phoenixseal.presence.service;

import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Mono;

class PresenceSchedulerServiceTest {

  PresenceDerivationService derivationService;

  PresenceSchedulerService schedulerService;

  @BeforeEach
  void setUp() {
    derivationService = org.mockito.Mockito.mock(PresenceDerivationService.class);
    schedulerService = new PresenceSchedulerService(derivationService);
  }

  @Test
  void doesNothingWhenSchedulerIsDisabled() {
    ReflectionTestUtils.setField(schedulerService, "enabled", false);

    schedulerService.runDerivationCycle();

    verifyNoInteractions(derivationService);
  }

  @Test
  void runsDerivationCycleWhenEnabled() {
    ReflectionTestUtils.setField(schedulerService, "enabled", true);
    when(derivationService.runDerivationCycle()).thenReturn(Mono.empty());

    schedulerService.runDerivationCycle();

    verify(derivationService, timeout(2000)).runDerivationCycle();
  }

  @Test
  void derivationErrorsAreLoggedAndSwallowed() {
    ReflectionTestUtils.setField(schedulerService, "enabled", true);
    when(derivationService.runDerivationCycle())
        .thenReturn(Mono.error(new IllegalStateException("boom")));

    schedulerService.runDerivationCycle();

    verify(derivationService, timeout(2000)).runDerivationCycle();
  }
}
