package io.phoenixseal.conversation.entity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.conversation.model.RetentionPolicy;
import jakarta.persistence.Converter;
import java.io.IOException;
import java.util.Map;

/**
 * JPA AttributeConverter for RetentionPolicy to JSONB.
 * Serialization always includes the "type" discriminator property;
 * deserialization maps the type field to the correct subclass.
 */
@Converter(autoApply = true)
public class RetentionPolicyConverter
    implements jakarta.persistence.AttributeConverter<RetentionPolicy, String> {

  private static final ObjectMapper objectMapper = new ObjectMapper()
      .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());

  @Override
  public String convertToDatabaseColumn(RetentionPolicy attribute) {
    if (attribute == null) {
      return "{\"type\": \"DEFAULT\"}";
    }
    try {
      // Always include the "type" discriminator so deserialization works
      if (attribute instanceof io.phoenixseal.conversation.model.RetentionPolicy.DefaultRetentionPolicy) {
        return "{\"type\": \"DEFAULT\"}";
      } else if (attribute instanceof io.phoenixseal.conversation.model.RetentionPolicy.TimeBasedRetentionPolicy) {
        io.phoenixseal.conversation.model.RetentionPolicy.TimeBasedRetentionPolicy tbp =
            (io.phoenixseal.conversation.model.RetentionPolicy.TimeBasedRetentionPolicy) attribute;
        return String.format("{\"type\": \"TIME_BASED\", \"ttlDays\": %d}", tbp.getTtlDays());
      } else if (attribute instanceof io.phoenixseal.conversation.model.RetentionPolicy.MessageCountRetentionPolicy) {
        io.phoenixseal.conversation.model.RetentionPolicy.MessageCountRetentionPolicy mcp =
            (io.phoenixseal.conversation.model.RetentionPolicy.MessageCountRetentionPolicy) attribute;
        return String.format("{\"type\": \"MESSAGE_COUNT\", \"maxMessages\": %d}", mcp.getMaxMessages());
      } else {
        return objectMapper.writeValueAsString(attribute);
      }
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException("Failed to serialize RetentionPolicy", e);
    }
  }

  @Override
  public RetentionPolicy convertToEntityAttribute(String dbData) {
    if (dbData == null || dbData.isBlank()) {
      return RetentionPolicy.defaultPolicy();
    }
    try {
      Map<String, Object> map = objectMapper.readValue(dbData, Map.class);
      String type = (String) map.get("type");
      return switch (type) {
        case "DEFAULT" -> RetentionPolicy.defaultPolicy();
        case "TIME_BASED" -> {
          int ttlDays = ((Number) map.get("ttlDays")).intValue();
          yield RetentionPolicy.timeBased(ttlDays);
        }
        case "MESSAGE_COUNT" -> {
          int maxMessages = ((Number) map.get("maxMessages")).intValue();
          yield RetentionPolicy.messageCount(maxMessages);
        }
        default -> RetentionPolicy.defaultPolicy();
      };
    } catch (IOException e) {
      throw new IllegalArgumentException("Failed to deserialize RetentionPolicy", e);
    }
  }
}