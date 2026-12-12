package io.phoenixseal.conversation.exception;

import java.util.List;
import java.util.stream.Collectors;

import io.phoenixseal.contracts.problem.Problem;
import io.phoenixseal.contracts.problem.ProblemField;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Global exception handler for conversation service.
 * Returns RFC 7807 problem details.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  @ExceptionHandler(ConversationException.class)
  /**
   * Handles conversation-specific exceptions.
   *
   * @param ex the conversation exception
   * @return the problem detail response
   */
  public ResponseEntity<Problem> handleConversationException(ConversationException ex) {
    log.warn("Conversation error [{}]: {}", ex.getCode(), ex.getMessage());
    return ResponseEntity.status(ex.getStatus()).body(ex.toProblem());
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  /**
   * Handles validation exceptions from @Valid annotated parameters.
   *
   * @param ex the validation exception
   * @return the problem detail response
   */
  public ResponseEntity<Problem> handleValidationException(MethodArgumentNotValidException ex) {
    List<ProblemField> fields = ex.getBindingResult().getFieldErrors().stream()
        .map(this::toProblemField)
        .collect(Collectors.toList());

    Problem problem = Problem.builder()
        .type("about:blank")
        .title("Validation Failed")
        .status(HttpStatus.BAD_REQUEST.value())
        .detail("Request validation failed")
        .code("VALIDATION_ERROR")
        .errors(fields)
        .build();

    log.warn("Validation error: {}", problem.getDetail());
    return ResponseEntity.badRequest().body(problem);
  }

  @ExceptionHandler(ConstraintViolationException.class)
  /**
   * Handles constraint violation exceptions from @Validated on method parameters.
   *
   * @param ex the constraint violation exception
   * @return the problem detail response
   */
  public ResponseEntity<Problem> handleConstraintViolation(ConstraintViolationException ex) {
    List<ProblemField> fields = ex.getConstraintViolations().stream()
        .map(v -> ProblemField.builder()
            .pointer(v.getPropertyPath().toString())
            .detail(v.getMessage())
            .build())
        .collect(Collectors.toList());

    Problem problem = Problem.builder()
        .type("about:blank")
        .title("Validation Failed")
        .status(HttpStatus.BAD_REQUEST.value())
        .detail("Constraint validation failed")
        .code("VALIDATION_ERROR")
        .errors(fields)
        .build();

    return ResponseEntity.badRequest().body(problem);
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  /**
   * Handles malformed request body exceptions.
   *
   * @param ex the HTTP message not readable exception
   * @return the problem detail response
   */
  public ResponseEntity<Problem> handleHttpMessageNotReadable(HttpMessageNotReadableException ex) {
    Problem problem = Problem.builder()
        .type("about:blank")
        .title("Malformed Request")
        .status(HttpStatus.BAD_REQUEST.value())
        .detail("Request body is malformed or missing")
        .code("MALFORMED_REQUEST")
        .build();

    return ResponseEntity.badRequest().body(problem);
  }

  @ExceptionHandler(IllegalArgumentException.class)
  /**
   * Handles illegal argument exceptions.
   *
   * @param ex the illegal argument exception
   * @return the problem detail response
   */
  public ResponseEntity<Problem> handleIllegalArgument(IllegalArgumentException ex) {
    Problem problem = Problem.builder()
        .type("about:blank")
        .title("Bad Request")
        .status(HttpStatus.BAD_REQUEST.value())
        .detail(ex.getMessage())
        .code("INVALID_ARGUMENT")
        .build();

    return ResponseEntity.badRequest().body(problem);
  }

  @ExceptionHandler(Exception.class)
  /**
   * Handles generic unexpected exceptions.
   *
   * @param ex the exception
   * @return the problem detail response
   */
  public ResponseEntity<Problem> handleGeneric(Exception ex) {
    log.error("Unexpected error: {}", ex.getMessage(), ex);

    Problem problem = Problem.builder()
        .type("about:blank")
        .title("Internal Server Error")
        .status(HttpStatus.INTERNAL_SERVER_ERROR.value())
        .detail("An unexpected error occurred")
        .code("INTERNAL_ERROR")
        .build();

    return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(problem);
  }

  /**
   * Converts a field error to a problem field.
   *
   * @param error the field error
   * @return the problem field
   */
  private ProblemField toProblemField(FieldError error) {
    return ProblemField.builder()
        .pointer(error.getField())
        .detail(error.getDefaultMessage())
        .build();
  }
}