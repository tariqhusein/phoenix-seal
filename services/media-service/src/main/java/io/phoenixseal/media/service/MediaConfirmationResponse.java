package io.phoenixseal.media.service;

import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Response for upload confirmation: the confirmed media id and its lifecycle status. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MediaConfirmationResponse {

  private UUID mediaId;

  private String status;

  private boolean confirmed;
}
