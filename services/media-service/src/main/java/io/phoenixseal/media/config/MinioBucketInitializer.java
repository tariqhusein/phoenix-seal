package io.phoenixseal.media.config;

import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.SetBucketLifecycleArgs;
import io.minio.messages.Expiration;
import io.minio.messages.LifecycleConfiguration;
import io.minio.messages.LifecycleRule;
import io.minio.messages.RuleFilter;
import io.minio.messages.Status;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Ensures the media bucket exists and applies the storage lifecycle rule that expires abandoned
 * uploads automatically (E04-OQ-3, Option A).
 *
 * <p>Provisioning failures are logged and swallowed so a storage outage at startup never blocks
 * the service or text messaging; {@link #ensureProvisioned()} is retried by media operations so
 * media requests return 503 while storage is unavailable and recover once it returns.
 */
@Component
public class MinioBucketInitializer implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(MinioBucketInitializer.class);

  private final MinioClient minioClient;
  private final String bucketName;
  private final int expiryDays;
  private final AtomicBoolean provisioned = new AtomicBoolean();

  /**
   * Creates the initializer for the configured bucket.
   *
   * @param minioClient the MinIO client
   * @param bucketName the media bucket name
   * @param expiryDays lifecycle expiry in days for stored blobs
   */
  public MinioBucketInitializer(
      MinioClient minioClient,
      @Value("${phoenixseal.media.minio.bucket:phoenixseal-media}") String bucketName,
      @Value("${phoenixseal.media.lifecycle-expiry-days:1}") int expiryDays) {
    this.minioClient = minioClient;
    this.bucketName = bucketName;
    this.expiryDays = expiryDays;
  }

  @Override
  public void run(ApplicationArguments args) {
    try {
      ensureProvisioned();
    } catch (Exception e) {
      log.warn("Media bucket initialization skipped for {}: {}", bucketName, e.getMessage());
    }
  }

  /**
   * Creates the bucket when missing and applies the abandoned-upload expiry rule, retrying on the
   * next call when storage was unavailable previously.
   *
   * @throws Exception when object storage cannot be reached or updated
   */
  public void ensureProvisioned() throws Exception {
    if (provisioned.get()) {
      return;
    }
    synchronized (this) {
      if (provisioned.get()) {
        return;
      }
      boolean exists =
          minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucketName).build());
      if (!exists) {
        minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucketName).build());
      }
      LifecycleRule rule =
          new LifecycleRule(
              Status.ENABLED,
              null,
              new Expiration((io.minio.messages.ResponseDate) null, expiryDays, null),
              new RuleFilter("media/pending/"),
              "expire-abandoned-media",
              null,
              null,
              null);
      minioClient.setBucketLifecycle(
          SetBucketLifecycleArgs.builder()
              .bucket(bucketName)
              .config(new LifecycleConfiguration(List.of(rule)))
              .build());
      provisioned.set(true);
    }
  }
}
