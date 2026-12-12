package io.phoenixseal.conversation.model;

import io.phoenixseal.conversation.entity.RetentionPolicyConverter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for RetentionPolicyConverter.
 * Note: Deserialization tests require Spring-configured ObjectMapper with polymorphic type handling.
 * This test focuses on serialization which works with the converter's ObjectMapper.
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
        assertTrue(json.contains("\"type\":\"DEFAULT\""));
    }

    @Test
    void convertToDatabaseColumn_timeBasedPolicy_returnsJson() {
        // Given
        RetentionPolicy policy = RetentionPolicy.timeBased(30);

        // When
        String json = converter.convertToDatabaseColumn(policy);

        // Then
        assertNotNull(json);
        assertTrue(json.contains("\"type\":\"TIME_BASED\""));
        assertTrue(json.contains("\"ttlDays\":30"));
    }

    @Test
    void convertToDatabaseColumn_messageCountPolicy_returnsJson() {
        // Given
        RetentionPolicy policy = RetentionPolicy.messageCount(100);

        // When
        String json = converter.convertToDatabaseColumn(policy);

        // Then
        assertNotNull(json);
        assertTrue(json.contains("\"type\":\"MESSAGE_COUNT\""));
        assertTrue(json.contains("\"maxMessages\":100"));
    }

    @Test
    void convertToDatabaseColumn_null_returnsDefaultJson() {
        // When
        String json = converter.convertToDatabaseColumn(null);

        // Then
        assertNotNull(json);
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
    void convertToEntityAttribute_invalidJson_throwsException() {
        // When/Then
        assertThrows(IllegalArgumentException.class,
                () -> converter.convertToEntityAttribute("invalid json"));
    }

    @ParameterizedTest
    @MethodSource("timeBasedPolicies")
    void serializationRoundTrip_timeBasedPolicy(int ttlDays) {
        // Given
        RetentionPolicy original = RetentionPolicy.timeBased(ttlDays);

        // When
        String json = converter.convertToDatabaseColumn(original);
        
        // Then - verify JSON contains expected fields
        assertTrue(json.contains("\"type\":\"TIME_BASED\""));
        assertTrue(json.contains("\"ttlDays\":" + ttlDays));
    }

    @ParameterizedTest
    @MethodSource("messageCountPolicies")
    void serializationRoundTrip_messageCountPolicy(int maxMessages) {
        // Given
        RetentionPolicy original = RetentionPolicy.messageCount(maxMessages);

        // When
        String json = converter.convertToDatabaseColumn(original);
        
        // Then - verify JSON contains expected fields
        assertTrue(json.contains("\"type\":\"MESSAGE_COUNT\""));
        assertTrue(json.contains("\"maxMessages\":" + maxMessages));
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