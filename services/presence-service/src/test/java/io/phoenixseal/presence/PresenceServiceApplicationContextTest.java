package io.phoenixseal.presence;

import static org.assertj.core.api.Assertions.assertThat;

import io.phoenixseal.presence.repository.PresenceOutboxRepository;
import io.phoenixseal.presence.service.HeartbeatService;
import io.phoenixseal.presence.service.PresenceDerivationService;
import io.phoenixseal.presence.service.PresenceQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Boots the whole application context so bean wiring failures (for example an ambiguous constructor
 * or a missing property) surface in CI instead of at deploy time.
 */
@SpringBootTest(
    properties = {
      "spring.r2dbc.url=r2dbc:h2:mem:///presencedb;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
      "presence.scheduler.enabled=false"
    })
class PresenceServiceApplicationContextTest {

  @Autowired HeartbeatService heartbeatService;

  @Autowired PresenceDerivationService presenceDerivationService;

  @Autowired PresenceQueryService presenceQueryService;

  @Autowired PresenceOutboxRepository presenceOutboxRepository;

  @Test
  void contextLoadsWithAllCoreServicesAndInitializedSchema() {
    assertThat(heartbeatService).isNotNull();
    assertThat(presenceDerivationService).isNotNull();
    assertThat(presenceQueryService).isNotNull();
    assertThat(presenceOutboxRepository.count().block()).isZero();
    assertThat(presenceOutboxRepository.findUnpublished(1).collectList().block()).isEmpty();
  }
}
