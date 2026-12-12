package io.phoenixseal.conversation.entity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.conversation.model.RetentionPolicy;
import jakarta.persistence.Converter;
import java.io.IOException;

/**
 * JPA AttributeConverter for RetentionPolicy to JSONB.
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
      return objectMapper.writeValueAsString(attribute);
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
      return objectMapper.readValue(dbData, RetentionPolicy.class);
    } catch (IOException e) {
      throw new IllegalArgumentException("Failed to deserialize RetentionPolicy", e);
    }
  }
}