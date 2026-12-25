package io.phoenixseal.media.repository;

import io.phoenixseal.media.domain.MediaAttachment;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link MediaAttachment} metadata rows. */
public interface MediaAttachmentRepository extends JpaRepository<MediaAttachment, UUID> {

  /**
   * Finds an attachment by media id.
   *
   * @param mediaId the media attachment id
   * @return the attachment when present
   */
  Optional<MediaAttachment> findByMediaId(UUID mediaId);

  /**
   * Counts attachments in a status created before a cutoff instant.
   *
   * @param status the lifecycle status to count
   * @param cutoff the exclusive creation-time cutoff
   * @return number of matching attachments
   */
  long countByStatusAndCreatedAtBefore(MediaAttachment.Status status, Instant cutoff);

  /**
   * Finds attachments by conversation id.
   *
   * @param conversationId the conversation id
   * @return matching attachments
   */
  List<MediaAttachment> findByConversationId(UUID conversationId);
}
