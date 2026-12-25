package io.phoenixseal.media.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.phoenixseal.media.domain.MediaAttachment;
import io.phoenixseal.media.repository.MediaAttachmentRepository;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MediaMetricsTest {

  private MediaAttachmentRepository attachments;
  private SimpleMeterRegistry registry;

  @BeforeEach
  void setUp() {
    attachments = mock(MediaAttachmentRepository.class);
    registry = new SimpleMeterRegistry();
  }

  @Test
  void countersIncrementWithExpectedMeterNames() {
    MediaMetrics metrics = new MediaMetrics(registry, attachments, 120L);
    metrics.urlsIssued();
    metrics.urlsConfirmed();
    metrics.oversizeRefused();
    metrics.expiredUrlFailure();
    metrics.downloadsIssued();
    metrics.downloadsServed();

    assertThat(registry.get("media.urls.issued").counter().count()).isEqualTo(1.0);
    assertThat(registry.get("media.urls.confirmed").counter().count()).isEqualTo(1.0);
    assertThat(registry.get("media.oversize.refused").counter().count()).isEqualTo(1.0);
    assertThat(registry.get("media.expired.url.failures").counter().count()).isEqualTo(1.0);
    assertThat(registry.get("media.downloads.issued").counter().count()).isEqualTo(1.0);
    assertThat(registry.get("media.downloads.served").counter().count()).isEqualTo(1.0);
  }

  @Test
  void abandonedUploadGaugeReadsPendingCountOlderThanUploadTtl() {
    final Instant before = Instant.now();
    when(attachments.countByStatusAndCreatedAtBefore(eq(MediaAttachment.Status.PENDING), any()))
        .thenReturn(4L);
    ArgumentCaptor<Instant> cutoffCaptor = ArgumentCaptor.forClass(Instant.class);

    new MediaMetrics(registry, attachments, 120L);

    assertThat(registry.get("media.abandoned.upload.gc.count").gauge().value())
        .isEqualTo(4.0);
    verify(attachments)
        .countByStatusAndCreatedAtBefore(
            eq(MediaAttachment.Status.PENDING), cutoffCaptor.capture());
    Instant cutoff = cutoffCaptor.getValue();
    assertThat(cutoff)
        .isBetween(before.minusSeconds(120).minusSeconds(5), before.minusSeconds(115));

    when(attachments.countByStatusAndCreatedAtBefore(eq(MediaAttachment.Status.PENDING), any()))
        .thenReturn(7L);
    assertThat(registry.get("media.abandoned.upload.gc.count").gauge().value())
        .isEqualTo(7.0);
  }
}
