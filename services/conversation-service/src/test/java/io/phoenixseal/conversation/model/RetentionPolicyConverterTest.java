package io.phoenixseal.conversation.model;

import io.phoenixseal.conversation.entity.RetentionPolicyConverter;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for RetentionPolicyConverter.
 * The converter serializes the polymorphic policy with an explicit "type" discriminator and
 * deserializes by mapping the discriminator to the matching subclass.
 */
class RetentionPolicyConverterTest {

  private RetentionPolicyConverter converter = new RetentionPolicyConverter();

  @Test
  void convertToDatabaseColumn_defaultPolicy_returnsJson() {
    // Given
    RetentionPolicy policy = RetentionPolicy.defaultPolicy();

    // When
    String json = converter.convertToDatabaseColumn(policy);

    // Then
    assertNotNull(json);
    assertTrue(json.contains("\"type\": \"DEFAULT\""), "expected type discriminator, got: " + json);
  }

  @Test
  void convertToDatabaseColumn_timeBasedPolicy_returnsJson() {
    // Given
    RetentionPolicy policy = RetentionPolicy.timeBased(30);

    // When
    String json = converter.convertToDatabaseColumn(policy);

    // Then
    assertNotNull(json);
    assertTrue(json.contains("\"type\": \"TIME_BASED\""), "expected type discriminator, got: " + json);
    assertTrue(json.contains("\"ttlDays\": 30"));
  }

  @Test
  void convertToDatabaseColumn_messageCountPolicy_returnsJson() {
    // Given
    RetentionPolicy policy = RetentionPolicy.messageCount(100);

    // When
    String json = converter.convertToDatabaseColumn(policy);

    // Then
    assertNotNull(json);
    assertTrue(json.contains("\"type\": \"MESSAGE_COUNT\""), "expected type discriminator, got: " + json);
    assertTrue(json.contains("\"maxMessages\": 100"));
  }

  @Test
  void convertToDatabaseColumn_null_returnsDefaultJson() {
    // When
    String json = converter.convertToDatabaseColumn(null);

    // Then
    assertNotNull(json);
    // Converter returns default JSON with "type" field for null input
    assertEquals("{\"type\": \"DEFAULT\"}", json);
  }

  @Test
  void convertToEntityAttribute_null_returnsDefault() {
    // When
    RetentionPolicy policy = converter.convertToEntityAttribute(null);

    // Then
    assertNotNull(policy);
    assertEquals(RetentionPolicy.Type.DEFAULT, policy.getType());
  }

  @Test
  void convertToEntityAttribute_emptyString_returnsDefault() {
    // When
    RetentionPolicy policy = converter.convertToEntityAttribute("");

    // Then
    assertNotNull(policy);
    assertEquals(RetentionPolicy.Type.DEFAULT, policy.getType());
  }

  @Test
  void convertToEntityAttribute_roundTripsAllTypes() {
    RetentionPolicy original = RetentionPolicy.timeBased(7);
    RetentionPolicy restored = converter.convertToEntityAttribute(
        converter.convertToDatabaseColumn(original));
    assertTrue(restored instanceof RetentionPolicy.TimeBasedRetentionPolicy);
    assertEquals(7, ((RetentionPolicy.TimeBasedRetentionPolicy) restored).getTtlDays());

    RetentionPolicy countOriginal = RetentionPolicy.messageCount(500);
    RetentionPolicy countRestored = converter.convertToEntityAttribute(
        converter.convertToDatabaseColumn(countOriginal));
    assertTrue(countRestored instanceof RetentionPolicy.MessageCountRetentionPolicy);
    assertEquals(500, ((RetentionPolicy.MessageCountRetentionPolicy) countRestored).getMaxMessages());

    RetentionPolicy defaultRestored = converter.convertToEntityAttribute(
        converter.convertToDatabaseColumn(RetentionPolicy.defaultPolicy()));
    assertTrue(defaultRestored instanceof RetentionPolicy.DefaultRetentionPolicy);
  }

  @Test
  void convertToEntityAttribute_invalidJson_throwsException() {
    // When/Then
    assertThrows(IllegalArgumentException.class,
        () -> converter.convertToEntityAttribute("invalid json"));
  }

  @Test
  void convertToEntityAttribute_unknownType_returnsDefaultPolicy() {
    RetentionPolicy policy =
        converter.convertToEntityAttribute("{\"type\": \"UNKNOWN\"}");
    assertNotNull(policy);
    assertTrue(policy instanceof RetentionPolicy.DefaultRetentionPolicy);
  }

  @ParameterizedTest
  @MethodSource("timeBasedPolicies")
  void serializationRoundTrip_timeBasedPolicy(int ttlDays) {
    // Given
    RetentionPolicy original = RetentionPolicy.timeBased(ttlDays);

    // When
    String json = converter.convertToDatabaseColumn(original);

    // Then - verify JSON contains expected fields
    assertTrue(json.contains("\"type\": \"TIME_BASED\""));
    assertTrue(json.contains("\"ttlDays\": " + ttlDays));
  }

  @ParameterizedTest
  @MethodSource("messageCountPolicies")
  void serializationRoundTrip_messageCountPolicy(int maxMessages) {
    // Given
    RetentionPolicy original = RetentionPolicy.messageCount(maxMessages);

    // When
    String json = converter.convertToDatabaseColumn(original);

    // Then - verify JSON contains expected fields
    assertTrue(json.contains("\"type\": \"MESSAGE_COUNT\""));
    assertTrue(json.contains("\"maxMessages\": " + maxMessages));
  }

  @Test
  void convertToDatabaseColumn_customSubclass_serializesWithJackson() {
    String json =
        converter.convertToDatabaseColumn(
            new CustomRetentionPolicy());

    assertNotNull(json);
    assertTrue(json.contains("\"type\""));
  }

  private static final class CustomRetentionPolicy extends RetentionPolicy {
    CustomRetentionPolicy() {
      super(Type.DEFAULT);
    }
  }

  static Stream<Arguments> timeBasedPolicies() {
    return Stream.of(
        Arguments.of(1),
        Arguments.of(7),
        Arguments.of(30),
        Arguments.of(90),
        Arguments.of(365)
    );
  }

  static Stream<Arguments> messageCountPolicies() {
    return Stream.of(
        Arguments.of(100),
        Arguments.of(1000),
        Arguments.of(10000)
    );
  }
}
