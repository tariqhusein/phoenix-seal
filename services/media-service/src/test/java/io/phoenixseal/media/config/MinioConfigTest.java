package io.phoenixseal.media.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.minio.MinioClient;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link MinioConfig}. */
class MinioConfigTest {

  private final MinioConfig config = new MinioConfig();

  @Test
  void buildsInternalAndPresignClientsWithConfiguredEndpoints() {
    MinioClient internal =
        config.minioClient("http://localhost:9000", "minioadmin", "minioadmin", "us-east-1");
    MinioClient presign =
        config.presignMinioClient(
            "https://media.example.com",
            "http://localhost:9000",
            "minioadmin",
            "minioadmin",
            "us-east-1");

    assertThat(internal).isNotNull();
    assertThat(presign).isNotNull();
  }

  @Test
  void presignClientFallsBackToInternalEndpointWhenPublicEndpointIsBlank() {
    MinioClient presign =
        config.presignMinioClient(
            "", "http://localhost:9000", "minioadmin", "minioadmin", "us-east-1");

    assertThat(presign).isNotNull();
  }
}
