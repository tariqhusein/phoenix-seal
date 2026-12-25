package io.phoenixseal.media.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.phoenixseal.media.domain.MediaAttachment;
import io.phoenixseal.media.repository.MediaAttachmentRepository;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Media-flow counters and abandoned-upload gauge exposed through Prometheus (R15/R17).
 *
 * <p>Metric names are {@code media.urls.issued}, {@code media.urls.confirmed}, {@code
 * media.oversize.refused}, {@code media.expired.url.failures}, {@code media.downloads.issued},
 * {@code media.downloads.served}, and {@code media.abandoned.upload.gc.count}.
 */
@Component
public class MediaMetrics {

  private final Counter urlsIssued;
  private final Counter urlsConfirmed;
  private final Counter oversizeRefused;
  private final Counter expiredUrlFailures;
  private final Counter downloadsIssued;
  private final Counter downloadsServed;

  /**
   * Registers the media-flow meters and the abandoned-upload gauge.
   *
   * @param registry the meter registry
   * @param attachments the attachment repository used by the gauge query
   * @param uploadTtlSeconds the upload TTL after which a pending upload is abandoned
   */
  public MediaMetrics(
      MeterRegistry registry,
      MediaAttachmentRepository attachments,
      @Value("${phoenixseal.media.upload-ttl-seconds:120}") long uploadTtlSeconds) {
    this.urlsIssued =
        Counter.builder("media.urls.issued")
            .description("Presigned upload URLs issued")
            .register(registry);
    this.urlsConfirmed =
        Counter.builder("media.urls.confirmed")
            .description("Uploads confirmed and registered")
            .register(registry);
    this.oversizeRefused =
        Counter.builder("media.oversize.refused")
            .description("Uploads refused for exceeding declared or maximum size")
            .register(registry);
    this.expiredUrlFailures =
        Counter.builder("media.expired.url.failures")
            .description("Expired presigned URL observations")
            .register(registry);
    this.downloadsIssued =
        Counter.builder("media.downloads.issued")
            .description("Presigned download URLs issued")
            .register(registry);
    this.downloadsServed =
        Counter.builder("media.downloads.served")
            .description("Verified downloadable media blobs served by URL issuance")
            .register(registry);
    Gauge.builder(
            "media.abandoned.upload.gc.count",
            attachments,
            repo ->
                repo.countByStatusAndCreatedAtBefore(
                    MediaAttachment.Status.PENDING,
                    Instant.now().minusSeconds(uploadTtlSeconds)))
        .description("Pending uploads older than the upload TTL awaiting lifecycle expiry")
        .strongReference(true)
        .register(registry);
  }

  /** Increments the presigned upload URL counter. */
  public void urlsIssued() {
    urlsIssued.increment();
  }

  /** Increments the confirmed upload counter. */
  public void urlsConfirmed() {
    urlsConfirmed.increment();
  }

  /** Increments the oversize refusal counter. */
  public void oversizeRefused() {
    oversizeRefused.increment();
  }

  /** Increments the expired presigned URL failure counter. */
  public void expiredUrlFailure() {
    expiredUrlFailures.increment();
  }

  /** Increments the download URL issuance counter. */
  public void downloadsIssued() {
    downloadsIssued.increment();
  }

  /** Increments the served-download counter. */
  public void downloadsServed() {
    downloadsServed.increment();
  }
}
