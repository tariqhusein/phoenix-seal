package io.phoenixseal.conversation.exception;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for ConversationException.
 */
class ConversationExceptionTest {

    @Test
    void notFound_createsException() {
        // When
        ConversationException ex = ConversationException.notFound("123");

        // Then
        assertEquals("CONVERSATION_NOT_FOUND", ex.getCode());
        assertEquals("Conversation not found: 123", ex.getMessage());
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatus());
    }

    @Test
    void invalidArgument_createsException() {
        // When
        ConversationException ex = ConversationException.invalidArgument("Invalid input");

        // Then
        assertEquals("INVALID_ARGUMENT", ex.getCode());
        assertEquals("Invalid input", ex.getMessage());
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }

    @Test
    void notParticipant_createsException() {
        // When
        ConversationException ex = ConversationException.notParticipant();

        // Then
        assertEquals("NOT_PARTICIPANT", ex.getCode());
        assertEquals("User is not a participant in this conversation", ex.getMessage());
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatus());
    }

    @Test
    void notAdmin_createsException() {
        // When
        ConversationException ex = ConversationException.notAdmin();

        // Then
        assertEquals("NOT_ADMIN", ex.getCode());
        assertEquals("Only admins can perform this action", ex.getMessage());
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
    }

    @Test
    void cannotCreateWithSelf_createsException() {
        // When
        ConversationException ex = ConversationException.cannotCreateWithSelf();

        // Then
        assertEquals("CANNOT_CREATE_WITH_SELF", ex.getCode());
        assertEquals("Cannot create a conversation with yourself", ex.getMessage());
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }

    @Test
    void invalidParticipantCountGroup_createsException() {
        // When
        ConversationException ex = ConversationException.invalidParticipantCountGroup();

        // Then
        assertEquals("INVALID_PARTICIPANT_COUNT", ex.getCode());
        assertEquals("Group conversation requires at least 2 participants", ex.getMessage());
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }

    @Test
    void participantLimitExceeded_createsException() {
        // When
        ConversationException ex = ConversationException.participantLimitExceeded(20);

        // Then
        assertEquals("PARTICIPANT_LIMIT_EXCEEDED", ex.getCode());
        assertEquals("Participant limit exceeded: maximum 20 participants", ex.getMessage());
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }

    @Test
    void contactPendingApproval_createsException() {
        // When
        ConversationException ex = ConversationException.contactPendingApproval();

        // Then
        assertEquals("CONTACT_PENDING_APPROVAL", ex.getCode());
        assertEquals("Contact request is pending approval", ex.getMessage());
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
    }

    @Test
    void blockedByRecipient_createsException() {
        // When
        ConversationException ex = ConversationException.blockedByRecipient();

        // Then
        assertEquals("BLOCKED_BY_RECIPIENT", ex.getCode());
        assertEquals("Cannot create conversation: blocked by recipient", ex.getMessage());
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
    }

    @Test
    void recordAlreadyApproved_createsException() {
        // When
        ConversationException ex = ConversationException.recordAlreadyApproved();

        // Then
        assertEquals("RECORD_ALREADY_APPROVED", ex.getCode());
        assertEquals("A record request is already approved for this conversation", ex.getMessage());
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }

    @Test
    void cannotApproveOwnRequest_createsException() {
        // When
        ConversationException ex = ConversationException.cannotApproveOwnRequest();

        // Then
        assertEquals("CANNOT_APPROVE_OWN_REQUEST", ex.getCode());
        assertEquals("Cannot approve your own record request", ex.getMessage());
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
    }

    @Test
    void recordRequestNotFound_createsException() {
        // When
        ConversationException ex = ConversationException.recordRequestNotFound();

        // Then
        assertEquals("RECORD_REQUEST_NOT_FOUND", ex.getCode());
        assertEquals("Record request not found", ex.getMessage());
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatus());
    }

    @Test
    void constructor_setsFields() {
        // When
        ConversationException ex = new ConversationException("TEST_CODE", "Test message", HttpStatus.BAD_REQUEST);

        // Then
        assertEquals("TEST_CODE", ex.getCode());
        assertEquals("Test message", ex.getMessage());
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }

    @Test
    void toProblem_convertsToProblem() {
        // Given
        ConversationException ex = ConversationException.notFound("123");

        // When
        var problem = ex.toProblem();

        // Then
        assertEquals("CONVERSATION_NOT_FOUND", problem.getCode());
        assertEquals("Conversation not found: 123", problem.getDetail());
        assertEquals(HttpStatus.NOT_FOUND.value(), problem.getStatus());
    }
}