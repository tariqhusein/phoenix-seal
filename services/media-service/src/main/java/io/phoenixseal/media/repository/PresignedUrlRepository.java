package io.phoenixseal.media.repository;

import io.phoenixseal.media.domain.PresignedUrl;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for issued presigned URL records. */
public interface PresignedUrlRepository extends JpaRepository<PresignedUrl, UUID> {

  /**
   * Finds the most recently created presigned URL for a media attachment and operation.
   *
   * @param mediaId the media attachment id
   * @param operation the URL operation
   * @return the latest matching URL when present
   */
  Optional<PresignedUrl> findTopByMediaIdAndOperationOrderByCreatedAtDesc(
      UUID mediaId, PresignedUrl.Operation operation);

  /**
   * Deletes all presigned URL records for a media attachment.
   *
   * @param mediaId the media attachment id
   * @return number of rows deleted
   */
  long deleteByMediaId(UUID mediaId);
}
