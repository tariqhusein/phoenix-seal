package io.phoenixseal.contracts.message;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;

/**
 * POST /api/v1/messages request. Wire shape per ADR-0002 &#167;2.1.
 */
@Data
@JsonPropertyOrder({"conversationId", "clientMessageId", "contentType", "envelopes"})
public class SendMessageRequest {

    public enum ContentType {
        CIPHERTEXT
    }

    @NotNull
    private UUID conversationId;

    @NotNull
    @Size(min = 1, max = 128)
    private String clientMessageId;

    @NotNull
    private ContentType contentType = ContentType.CIPHERTEXT;

    @NotNull
    @Size(min = 1, max = 100)
    private List<Envelope> envelopes;
}
