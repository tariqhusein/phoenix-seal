package io.phoenixseal.conversation.exception;

import io.phoenixseal.contracts.problem.Problem;
import io.phoenixseal.contracts.problem.ProblemField;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for GlobalExceptionHandler.
 */
class GlobalExceptionHandlerTest {

  private GlobalExceptionHandler exceptionHandler = new GlobalExceptionHandler();

  @Test
  void handleConversationException_returnsProblem() {
    // Given
    ConversationException ex = ConversationException.notFound("123");

    // When
    ResponseEntity<Problem> response = exceptionHandler.handleConversationException(ex);

    // Then
    assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    assertNotNull(response.getBody());
    Problem problem = response.getBody();
    assertEquals("Conversation not found: 123", problem.getDetail());
    assertEquals("CONVERSATION_NOT_FOUND", problem.getCode());
  }

  @Test
  void handleConversationException_conflict_returns409() {
    // Given
    ConversationException ex = ConversationException.invalidArgument("Duplicate participants");

    // When
    ResponseEntity<Problem> response = exceptionHandler.handleConversationException(ex);

    // Then
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    Problem problem = response.getBody();
    assertEquals("Duplicate participants", problem.getDetail());
    assertEquals("INVALID_ARGUMENT", problem.getCode());
  }

  @Test
  void handleValidationException_returnsProblem() {
    // Given
    BindingResult bindingResult = mock(BindingResult.class);
    when(bindingResult.getFieldErrors()).thenReturn(List.of(
        new FieldError("test", "name", "must not be blank"),
        new FieldError("test", "description", "size must be between 1 and 500")
    ));
    MethodArgumentNotValidException ex = new MethodArgumentNotValidException(null, bindingResult);

    // When
    ResponseEntity<Problem> response = exceptionHandler.handleValidationException(ex);

    // Then
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    Problem problem = response.getBody();
    assertEquals("Request validation failed", problem.getDetail());
    assertEquals("VALIDATION_ERROR", problem.getCode());
    assertNotNull(problem.getErrors());
    assertEquals(2, problem.getErrors().size());
  }

  @Test
  void handleConstraintViolation_returnsProblem() {
    // Given
    Path path = mock(Path.class);
    Iterator<Path.Node> iterator = mock(Iterator.class);
    when(path.iterator()).thenReturn(iterator);
    when(iterator.hasNext()).thenReturn(true, false);
    Path.Node node = mock(Path.Node.class);
    when(node.getName()).thenReturn("name");
    when(iterator.next()).thenReturn(node);

    ConstraintViolation<?> violation = mock(ConstraintViolation.class);
    when(violation.getPropertyPath()).thenReturn(path);
    when(violation.getMessage()).thenReturn("must not be blank");
    ConstraintViolationException ex = new ConstraintViolationException("Validation failed", Set.of(violation));

    // When
    ResponseEntity<Problem> response = exceptionHandler.handleConstraintViolation(ex);

    // Then
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    Problem problem = response.getBody();
    assertEquals("Constraint validation failed", problem.getDetail());
    assertEquals("VALIDATION_ERROR", problem.getCode());
    assertNotNull(problem.getErrors());
    assertEquals(1, problem.getErrors().size());
  }

  @Test
  void handleHttpMessageNotReadable_returnsProblem() {
    // Given
    HttpMessageNotReadableException ex = new HttpMessageNotReadableException(
        "Malformed JSON", (Throwable) null, (org.springframework.http.HttpInputMessage) null);

    // When
    ResponseEntity<Problem> response = exceptionHandler.handleHttpMessageNotReadable(ex);

    // Then
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    Problem problem = response.getBody();
    assertEquals("Request body is malformed or missing", problem.getDetail());
    assertEquals("MALFORMED_REQUEST", problem.getCode());
  }

  @Test
  void handleIllegalArgument_returnsProblem() {
    // Given
    IllegalArgumentException ex = new IllegalArgumentException("Invalid argument");

    // When
    ResponseEntity<Problem> response = exceptionHandler.handleIllegalArgument(ex);

    // Then
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    Problem problem = response.getBody();
    assertEquals("Invalid argument", problem.getDetail());
    assertEquals("INVALID_ARGUMENT", problem.getCode());
  }

  @Test
  void handleGenericException_returnsProblem() {
    // Given
    RuntimeException ex = new RuntimeException("Unexpected error");

    // When
    ResponseEntity<Problem> response = exceptionHandler.handleGeneric(ex);

    // Then
    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
    Problem problem = response.getBody();
    assertEquals("An unexpected error occurred", problem.getDetail());
    assertEquals("INTERNAL_ERROR", problem.getCode());
  }

  @Test
  void handleNoResourceFound_returns404Problem() {
    // Given: a request for a static resource or unexposed endpoint (e.g. /actuator/env)
    org.springframework.web.servlet.resource.NoResourceFoundException ex =
        new org.springframework.web.servlet.resource.NoResourceFoundException(
            org.springframework.http.HttpMethod.GET, "/actuator/env", "actuator/env");

    // When
    ResponseEntity<Problem> response = exceptionHandler.handleNoResourceFound(ex);

    // Then
    assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    Problem problem = response.getBody();
    assertEquals("Unknown route", problem.getDetail());
    assertEquals("not-found", problem.getCode());
  }
}