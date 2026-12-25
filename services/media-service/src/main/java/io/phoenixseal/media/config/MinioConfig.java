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
   * @return the configured MinIO client
   */
  @Bean
  public MinioClient minioClient(
      @Value("${phoenixseal.media.minio.endpoint:http://localhost:9000}") String endpoint,
      @Value("${phoenixseal.media.minio.access-key:minioadmin}") String accessKey,
      @Value("${phoenixseal.media.minio.secret-key:minioadmin}") String secretKey) {
    return MinioClient.builder().endpoint(endpoint).credentials(accessKey, secretKey).build();
  }

  /**
   * Creates the MinIO client used only to sign client-facing presigned URLs. It signs with the
   * same credentials but the public endpoint clients use to reach object storage, while internal
   * object operations use the service-network endpoint.
   *
   * @param publicEndpoint the client-facing object storage endpoint, or blank to use the endpoint
   * @param endpoint the internal object storage endpoint
   * @param accessKey the access key
   * @param secretKey the secret key
   * @return the configured presign client
   */
  @Bean("presignMinioClient")
  public MinioClient presignMinioClient(
      @Value("${phoenixseal.media.minio.public-endpoint:}") String publicEndpoint,
      @Value("${phoenixseal.media.minio.endpoint:http://localhost:9000}") String endpoint,
      @Value("${phoenixseal.media.minio.access-key:minioadmin}") String accessKey,
      @Value("${phoenixseal.media.minio.secret-key:minioadmin}") String secretKey) {
    String resolved = publicEndpoint.isBlank() ? endpoint : publicEndpoint;
    return MinioClient.builder().endpoint(resolved).credentials(accessKey, secretKey).build();
  }
}
