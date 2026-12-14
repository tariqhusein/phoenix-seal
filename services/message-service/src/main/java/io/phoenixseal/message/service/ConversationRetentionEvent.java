package io.phoenixseal.message.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Locale;
import lombok.Data;

/**
 * Payload shape shared by {@code conversation.created} and {@code conversation.retention.updated}
 * events, reduced to the fields the retention projection needs. Unknown fields are ignored
 * because the producer payload carries participants and metadata this service does not store.
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class ConversationRetentionEvent {

  private String conversationId;

  private RetentionPolicy retentionPolicy;

  /** Retention policy as serialized by conversation-service, quirks included. */
  @Data
  @JsonIgnoreProperties(ignoreUnknown = true)
  public static class RetentionPolicy {

    private String type;

    private String retentionType;

    private String retentioType;

    private Integer ttlDays;

    private Integer maxMessages;

    /** Resolves the policy type from whichever field the producer populated, upper-cased. */
    public String effectiveType() {
      String resolved = firstNonBlank(type, retentionType, retentioType);
      return resolved == null ? null : resolved.trim().toUpperCase(Locale.ROOT);
    }

    private static String firstNonBlank(String... values) {
      for (String value : values) {
        if (value != null && !value.isBlank()) {
          return value;
        }
      }
      return null;
    }
  }
}
