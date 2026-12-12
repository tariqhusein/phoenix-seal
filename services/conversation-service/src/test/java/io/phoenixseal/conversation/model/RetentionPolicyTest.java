package io.phoenixseal.conversation.model;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for RetentionPolicy validation.
 */
class RetentionPolicyTest {

  private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

  @Test
  void defaultPolicy_isValid() {
    RetentionPolicy policy = RetentionPolicy.defaultPolicy();
    // DefaultRetentionPolicy has field "retentioType" (typo in production code)
    // Use reflection or cast to access the correct getter
    assertEquals(RetentionPolicy.Type.DEFAULT, getRetentionType(policy));

    Set<ConstraintViolation<RetentionPolicy>> violations = validator.validate(policy);
    assertTrue(violations.isEmpty());
  }

  private RetentionPolicy.Type getRetentionType(RetentionPolicy policy) {
    if (policy instanceof RetentionPolicy.DefaultRetentionPolicy) {
      return ((RetentionPolicy.DefaultRetentionPolicy) policy).getRetentioType();
    }
    return policy.getRetentionType();
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 30, 180, 365})
  void timeBasedPolicy_validTtlDays(int ttlDays) {
    RetentionPolicy policy = RetentionPolicy.timeBased(ttlDays);
    assertEquals(RetentionPolicy.Type.TIME_BASED, policy.getRetentionType());
    assertEquals(ttlDays, ((RetentionPolicy.TimeBasedRetentionPolicy) policy).getTtlDays());

    Set<ConstraintViolation<RetentionPolicy>> violations = validator.validate(policy);
    assertTrue(violations.isEmpty(), "Expected valid for ttlDays=" + ttlDays);
  }

  @ParameterizedTest
  @ValueSource(ints = {0, -1, 366, 1000})
  void timeBasedPolicy_invalidTtlDays(int ttlDays) {
    RetentionPolicy policy = RetentionPolicy.timeBased(ttlDays);
    Set<ConstraintViolation<RetentionPolicy>> violations = validator.validate(policy);
    assertFalse(violations.isEmpty(), "Expected invalid for ttlDays=" + ttlDays);
    assertTrue(violations.stream().anyMatch(v -> v.getMessage().contains("ttlDays")));
  }

  @ParameterizedTest
  @ValueSource(ints = {100, 500, 1000, 5000, 10000})
  void messageCountPolicy_validMaxMessages(int maxMessages) {
    RetentionPolicy policy = RetentionPolicy.messageCount(maxMessages);
    assertEquals(RetentionPolicy.Type.MESSAGE_COUNT, policy.getRetentionType());
    assertEquals(maxMessages, ((RetentionPolicy.MessageCountRetentionPolicy) policy).getMaxMessages());

    Set<ConstraintViolation<RetentionPolicy>> violations = validator.validate(policy);
    assertTrue(violations.isEmpty(), "Expected valid for maxMessages=" + maxMessages);
  }

  @ParameterizedTest
  @ValueSource(ints = {0, 50, 99, 10001, 20000})
  void messageCountPolicy_invalidMaxMessages(int maxMessages) {
    RetentionPolicy policy = RetentionPolicy.messageCount(maxMessages);
    Set<ConstraintViolation<RetentionPolicy>> violations = validator.validate(policy);
    assertFalse(violations.isEmpty(), "Expected invalid for maxMessages=" + maxMessages);
    assertTrue(violations.stream().anyMatch(v -> v.getMessage().contains("maxMessages")));
  }

  @Test
  void factoryMethods_createCorrectTypes() {
    assertEquals(RetentionPolicy.Type.DEFAULT, getRetentionType(RetentionPolicy.defaultPolicy()));
    assertEquals(RetentionPolicy.Type.TIME_BASED, RetentionPolicy.timeBased(30).getRetentionType());
    assertEquals(RetentionPolicy.Type.MESSAGE_COUNT, RetentionPolicy.messageCount(500).getRetentionType());
  }
}