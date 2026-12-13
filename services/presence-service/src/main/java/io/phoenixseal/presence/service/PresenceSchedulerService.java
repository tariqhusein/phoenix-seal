package io.phoenixseal.presence.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Scheduler service that runs the presence derivation cycle periodically. */
@Service
public class PresenceSchedulerService {

  private static final Logger log = LoggerFactory.getLogger(PresenceSchedulerService.class);

  private final PresenceDerivationService derivationService;

  @Value("${presence.scheduler.enabled:true}")
  private boolean enabled;

  @Value("${presence.derivation.interval-seconds:10}")
  private int intervalSeconds;

  /**
   * Creates the presence scheduler service.
   *
   * @param derivationService service that derives presence
   */
  public PresenceSchedulerService(PresenceDerivationService derivationService) {
    this.derivationService = derivationService;
  }

  /**
   * Runs the presence derivation cycle at the configured interval. Only runs if scheduler is
   * enabled.
   */
  @Scheduled(fixedDelayString = "${presence.derivation.interval-seconds:10}000")
  public void runDerivationCycle() {
    if (!enabled) {
      return;
    }

    derivationService
        .runDerivationCycle()
        .doOnSuccess(v -> log.trace("Scheduled derivation cycle completed"))
        .doOnError(e -> log.error("Scheduled derivation cycle failed", e))
        .subscribe();
  }
}
