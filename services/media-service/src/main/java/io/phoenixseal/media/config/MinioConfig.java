package io.phoenixseal.media.config;

import io.minio.MinioClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Builds the MinIO client used to sign URLs and verify/remove stored blobs. */
@Configuration
public class MinioConfig {

  /**
   * Creates the MinIO client for the configured endpoint and credentials.
   *
   * @param endpoint the object storage endpoint URL
   * @param accessKey the access key
   * @param secretKey the secret key
   * @param region the signing region; explicit so the SDK never queries the endpoint for it
   * @return the configured Minio client
   */
  @Bean
  public MinioClient minioClient(
      @Value("${phoenixseal.media.minio.endpoint:http://localhost:9000}") String endpoint,
      @Value("${phoenixseal.media.minio.access-key:minioadmin}") String accessKey,
      @Value("${phoenixseal.media.minio.secret-key:minioadmin}") String secretKey,
      @Value("${phoenixseal.media.minio.region:us-east-1}") String region) {
    return MinioClient.builder()
        .endpoint(endpoint)
        .credentials(accessKey, secretKey)
        .region(region)
        .build();
  }

  /**
   * Creates the MinIO client used only to sign client-facing presigned URLs. It signs with the
   * same credentials but the public endpoint clients use to reach object storage, while internal
   * object operations use the service-network endpoint.
   *
   * <p>The region must be explicit: presigning resolves the bucket region by querying the
   * endpoint, but the public endpoint is only reachable from the client's network, not from
   * inside this service's network.
   *
   * @param publicEndpoint the client-facing object storage endpoint, or blank to use the endpoint
   * @param endpoint the internal object storage endpoint
   * @param accessKey the access key
   * @param secretKey the secret key
   * @param region the signing region; explicit so presigning never queries the endpoint
   * @return the configured presign client
   */
  @Bean("presignMinioClient")
  public MinioClient presignMinioClient(
      @Value("${phoenixseal.media.minio.public-endpoint:}") String publicEndpoint,
      @Value("${phoenixseal.media.minio.endpoint:http://localhost:9000}") String endpoint,
      @Value("${phoenixseal.media.minio.access-key:minioadmin}") String accessKey,
      @Value("${phoenixseal.media.minio.secret-key:minioadmin}") String secretKey,
      @Value("${phoenixseal.media.minio.region:us-east-1}") String region) {
    String resolved = publicEndpoint.isBlank() ? endpoint : publicEndpoint;
    return MinioClient.builder()
        .endpoint(resolved)
        .credentials(accessKey, secretKey)
        .region(region)
        .build();
  }
}
