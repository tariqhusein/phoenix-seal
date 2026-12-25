package io.phoenixseal.contracts.message;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import lombok.Data;

/**
 * POST /api/v1/messages request. Wire shape per ADR-0002 &#167;2.1.
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = false)
@JsonPropertyOrder({"conversationId", "clientMessageId", "contentType", "envelopes", "mediaId"})
public class SendMessageRequest {

  /** Content type of a sent message; only {@code CIPHERTEXT} is accepted. */
  public enum ContentType {
    CIPHERTEXT
  }

  @NotNull private UUID conversationId;

  @NotNull
  @Size(min = 1, max = 128)
  private String clientMessageId;

  @NotNull private ContentType contentType = ContentType.CIPHERTEXT;

  @NotNull
  @Size(min = 1, max = 100)
  private List<Envelope> envelopes;

  /**
   * Optional mediaId referencing a registered media attachment. If present, the media must
   * already be confirmed; otherwise the send is rejected.
   */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  private String mediaId;
}
