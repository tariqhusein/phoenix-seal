package io.phoenixseal.conversation.exception;

import io.phoenixseal.contracts.problem.Problem;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Base exception for conversation service errors with RFC 7807 problem details.
 */
@ResponseStatus(HttpStatus.BAD_REQUEST)
public class ConversationException extends RuntimeException {

  private final String code;
  private final HttpStatus status;

  /**
   * Creates a new conversation exception with BAD_REQUEST status.
   *
   * @param code    the error code
   * @param message the error message
   */
  public ConversationException(String code, String message) {
    this(code, message, HttpStatus.BAD_REQUEST);
  }

  /**
   * Creates a new conversation exception with the specified status.
   *
   * @param code    the error code
   * @param message the error message
   * @param status  the HTTP status
   */
  public ConversationException(String code, String message, HttpStatus status) {
    super(message);
    this.code = code;
    this.status = status;
  }

  public String getCode() {
    return code;
  }

  public HttpStatus getStatus() {
    return status;
  }

  /**
   * Converts this exception to an RFC 7807 problem detail.
   *
   * @return the problem detail
   */
  public Problem toProblem() {
    Problem problem = new Problem();
    problem.setType("about:blank");
    problem.setTitle(status.getReasonPhrase());
    problem.setStatus(status.value());
    problem.setDetail(getMessage());
    problem.setCode(code);
    return problem;
  }

  /**
   * Conversation not found (404).
   */
  public static ConversationException notFound(String conversationId) {
    return new ConversationException("CONVERSATION_NOT_FOUND",
        "Conversation not found: " + conversationId, HttpStatus.NOT_FOUND);
  }

  /**
   * User is not a participant (404 - not 403 to avoid leaking existence).
   */
  public static ConversationException notParticipant() {
    return new ConversationException("NOT_PARTICIPANT",
        "User is not a participant in this conversation", HttpStatus.NOT_FOUND);
  }

  /**
   * User is not an admin (403).
   */
  public static ConversationException notAdmin() {
    return new ConversationException("NOT_ADMIN",
        "Only admins can perform this action", HttpStatus.FORBIDDEN);
  }

  /**
   * Participant limit exceeded (400).
   */
  public static ConversationException participantLimitExceeded(int limit) {
    return new ConversationException("PARTICIPANT_LIMIT_EXCEEDED",
        "Participant limit exceeded: maximum " + limit + " participants", HttpStatus.BAD_REQUEST);
  }

  /**
   * Contact pending approval (403).
   */
  public static ConversationException contactPendingApproval() {
    return new ConversationException("CONTACT_PENDING_APPROVAL",
        "Contact request is pending approval", HttpStatus.FORBIDDEN);
  }

  /**
   * Blocked by recipient (403).
   */
  public static ConversationException blockedByRecipient() {
    return new ConversationException("BLOCKED_BY_RECIPIENT",
        "Cannot create conversation: blocked by recipient", HttpStatus.FORBIDDEN);
  }

  /**
   * Cannot create conversation with self (400).
   */
  public static ConversationException cannotCreateWithSelf() {
    return new ConversationException("CANNOT_CREATE_WITH_SELF",
        "Cannot create a conversation with yourself", HttpStatus.BAD_REQUEST);
  }

  /**
   * Invalid participant count for 1:1 (400).
   */
  public static ConversationException invalidParticipantCountOneToOne() {
    return new ConversationException("INVALID_PARTICIPANT_COUNT",
        "1:1 conversation requires exactly one participant", HttpStatus.BAD_REQUEST);
  }

  /**
   * Invalid participant count for group (400).
   */
  public static ConversationException invalidParticipantCountGroup() {
    return new ConversationException("INVALID_PARTICIPANT_COUNT",
        "Group conversation requires at least 2 participants", HttpStatus.BAD_REQUEST);
  }

  /**
   * Retention policy validation error (400).
   */
  public static ConversationException invalidRetentionPolicy(String message) {
    return new ConversationException("INVALID_RETENTION_POLICY", message, HttpStatus.BAD_REQUEST);
  }

  /**
   * Invalid TTL days (400).
   */
  public static ConversationException invalidRetentionTtl() {
    return new ConversationException("INVALID_RETENTION_TTL",
        "ttlDays must be between 1 and 365", HttpStatus.BAD_REQUEST);
  }

  /**
   * Invalid max messages (400).
   */
  public static ConversationException invalidRetentionCount() {
    return new ConversationException("INVALID_RETENTION_COUNT",
        "maxMessages must be between 100 and 10000", HttpStatus.BAD_REQUEST);
  }

  /**
   * Record already approved (409).
   */
  public static ConversationException recordAlreadyApproved() {
    return new ConversationException("RECORD_ALREADY_APPROVED",
        "A record request is already approved for this conversation", HttpStatus.CONFLICT);
  }

  /**
   * Record request not found (404).
   */
  public static ConversationException recordRequestNotFound() {
    return new ConversationException("RECORD_REQUEST_NOT_FOUND",
        "Record request not found", HttpStatus.NOT_FOUND);
  }

  /**
   * Cannot approve own request (403).
   */
  public static ConversationException cannotApproveOwnRequest() {
    return new ConversationException("CANNOT_APPROVE_OWN_REQUEST",
        "Cannot approve your own record request", HttpStatus.FORBIDDEN);
  }

  /**
   * Cannot remove self (use leave endpoint) (400).
   */
  public static ConversationException cannotRemoveSelf() {
    return new ConversationException("CANNOT_REMOVE_SELF",
        "Use the leave endpoint to remove yourself", HttpStatus.BAD_REQUEST);
  }

  /**
   * User service unavailable (503).
   */
  public static ConversationException userServiceUnavailable() {
    return new ConversationException("USER_SERVICE_UNAVAILABLE",
        "User service is temporarily unavailable", HttpStatus.SERVICE_UNAVAILABLE);
  }

  /**
   * Invalid conversation type (400).
   */
  public static ConversationException invalidConversationType() {
    return new ConversationException("INVALID_CONVERSATION_TYPE",
        "Conversation type must be ONE_TO_ONE or GROUP", HttpStatus.BAD_REQUEST);
  }

  /**
   * Invalid argument (400).
   */
  public static ConversationException invalidArgument(String message) {
    return new ConversationException("INVALID_ARGUMENT", message, HttpStatus.BAD_REQUEST);
  }
}
