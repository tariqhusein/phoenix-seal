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
    return ResponseEntity
      .status(ex.getStatus())
      .body(ex.toProblem());
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  /**
   * Handles validation exceptions from @Valid annotated parameters.
   *
   * @param ex the validation exception
   * @return the problem detail response
   */
  public ResponseEntity<Problem> handleValidationException(MethodArgumentNotValidException ex) {
    List<ProblemField> fields = ex
      .getBindingResult()
      .getFieldErrors()
      .stream()
      .map(this::toProblemField)
      .collect(Collectors.toList());

    Problem problem = new Problem();
    problem.setType("about:blank");
    problem.setTitle("Validation Failed");
    problem.setStatus(HttpStatus.BAD_REQUEST.value());
    problem.setDetail("Request validation failed");
    problem.setCode("VALIDATION_ERROR");
    problem.setErrors(fields);

    log.warn("Validation error: {}", problem.getDetail());
    return ResponseEntity
      .badRequest()
      .body(problem);
  }

  @ExceptionHandler(ConstraintViolationException.class)
  /**
   * Handles constraint violation exceptions from @Validated on method parameters.
   *
   * @param ex the constraint violation exception
   * @return the problem detail response
   */
  public ResponseEntity<Problem> handleConstraintViolation(ConstraintViolationException ex) {
    List<ProblemField> fields = ex
        .getConstraintViolations()
        .stream()
        .map(v -> {
          var f = new ProblemField();
          f.setPointer(v.getPropertyPath().toString());
          f.setDetail(v.getMessage());
          return f;
        })
        .collect(Collectors.toList());

    Problem problem = new Problem();
    problem.setType("about:blank");
    problem.setTitle("Validation Failed");
    problem.setStatus(HttpStatus.BAD_REQUEST.value());
    problem.setDetail("Constraint validation failed");
    problem.setCode("VALIDATION_ERROR");
    problem.setErrors(fields);

    return ResponseEntity
      .badRequest()
      .body(problem);
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  /**
   * Handles malformed request body exceptions.
   *
   * @param ex the HTTP message not readable exception
   * @return the problem detail response
   */
  public ResponseEntity<Problem> handleHttpMessageNotReadable(HttpMessageNotReadableException ex) {
    Problem problem = new Problem();

    problem.setType("about:blank");
    problem.setTitle("Malformed Request");
    problem.setStatus(HttpStatus.BAD_REQUEST.value());
    problem.setDetail("Request body is malformed or missing");
    problem.setCode("MALFORMED_REQUEST");

    return ResponseEntity
      .badRequest()
      .body(problem);
  }

  @ExceptionHandler(IllegalArgumentException.class)
  /**
   * Handles illegal argument exceptions.
   *
   * @param ex the illegal argument exception
   * @return the problem detail response
   */
  public ResponseEntity<Problem> handleIllegalArgument(IllegalArgumentException ex) {
    Problem problem = new Problem();

    problem.setType("about:blank");
    problem.setTitle("Bad Request");
    problem.setStatus(HttpStatus.BAD_REQUEST.value());
    problem.setDetail(ex.getMessage());
    problem.setCode("INVALID_ARGUMENT");


    return ResponseEntity
      .badRequest()
      .body(problem);
  }

  @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
  /**
   * Handles a missing static or unexposed endpoint resource as 404.
   *
   * @param ex the missing resource exception
   * @return the problem detail response
   */
  public ResponseEntity<Problem> handleNoResourceFound(
      org.springframework.web.servlet.resource.NoResourceFoundException ex) {
    Problem problem = new Problem();

    problem.setType("about:blank");
    problem.setTitle("Not Found");
    problem.setStatus(HttpStatus.NOT_FOUND.value());
    problem.setDetail("Unknown route");
    problem.setCode("not-found");

    return ResponseEntity
      .status(HttpStatus.NOT_FOUND)
      .body(problem);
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

    Problem problem = new Problem();
    problem.setType("about:blank");
    problem.setTitle("Internal Server Error");
    problem.setStatus(HttpStatus.INTERNAL_SERVER_ERROR.value());
    problem.setDetail("An unexpected error occurred");
    problem.setCode("INTERNAL_ERROR");

    return ResponseEntity
      .status(HttpStatus.INTERNAL_SERVER_ERROR)
      .body(problem);
  }

  /**
   * Converts a field error to a problem field.
   *
   * @param error the field error
   * @return the problem field
   */
  private ProblemField toProblemField(FieldError error) {
    ProblemField problemField = new ProblemField();
    problemField.setPointer(error.getField());
    problemField.setDetail(error.getDefaultMessage());
    return problemField;
  }
}
