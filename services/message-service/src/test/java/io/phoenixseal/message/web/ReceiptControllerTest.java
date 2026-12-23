package io.phoenixseal.message.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.phoenixseal.common.web.GlobalProblemHandler;
import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.contracts.message.MessageStatusResponse;
import io.phoenixseal.contracts.message.ReceiptRequest;
import io.phoenixseal.contracts.message.ReceiptResponse;
import io.phoenixseal.message.domain.Receipt;
import io.phoenixseal.message.service.ReceiptService;
import io.phoenixseal.message.service.ReceiptService.ReceiptResult;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ReceiptControllerTest {

  private ReceiptService receiptService;
  private ReceiptController controller;
  private MockMvc mockMvc;
  private ObjectMapper objectMapper;

  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final UUID USER_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000011");
  private static final UUID DEVICE_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000111");
  private static final Long MESSAGE_SEQ = 42L;
  private static final String CLIENT_MESSAGE_ID = "receipt-1";
  private static final String CORRELATION_ID = "0123456789abcdef0123456789abcdef";

  @BeforeEach
  void setUp() {
    receiptService = mock(ReceiptService.class);
    controller = new ReceiptController(receiptService);
    mockMvc = MockMvcBuilders.standaloneSetup(controller)
        .setControllerAdvice(new GlobalProblemHandler())
        .build();
    objectMapper = new ObjectMapper();
    objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    objectMapper.registerModule(new JavaTimeModule());
  }

  private Receipt createReceipt(Receipt.ReceiptStatus status) {
    Receipt r = new Receipt();
    r.setId(UUID.randomUUID());
    r.setDeviceId(DEVICE_ID);
    r.setConversationId(CONVERSATION_ID);
    r.setMessageSeq(MESSAGE_SEQ);
    r.setStatus(status);
    r.setClientMessageId(CLIENT_MESSAGE_ID);
    r.setReceivedAt(Instant.now());
    r.setUpdatedAt(Instant.now());
    return r;
  }

  private ReceiptRequest createReceiptRequest(String status) {
    ReceiptRequest request = new ReceiptRequest();
    request.setConversationId(CONVERSATION_ID);
    request.setMessageSeq(MESSAGE_SEQ);
    request.setStatus(status);
    request.setClientMessageId(CLIENT_MESSAGE_ID);
    return request;
  }

  @Test
  void postReceipt_validDelivered_returns201() throws Exception {
    Receipt saved = createReceipt(Receipt.ReceiptStatus.DELIVERED);
    when(receiptService.postReceipt(
        eq(DEVICE_ID), eq(CONVERSATION_ID), eq(MESSAGE_SEQ),
        eq(Receipt.ReceiptStatus.DELIVERED), eq(CLIENT_MESSAGE_ID),
        eq(USER_ID), eq(CORRELATION_ID)))
        .thenReturn(new ReceiptResult(saved, true, false));

    MvcResult result = mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/receipts")
        .contentType(MediaType.APPLICATION_JSON)
        .header("X-User-Id", USER_ID.toString())
        .header("X-Device-Id", DEVICE_ID.toString())
        .header("X-Correlation-ID", CORRELATION_ID)
        .content(objectMapper.writeValueAsString(createReceiptRequest("DELIVERED"))))
        .andExpect(MockMvcResultMatchers.status().isCreated())
        .andReturn();

    ReceiptResponse response = objectMapper.readValue(
        result.getResponse().getContentAsString(), ReceiptResponse.class);
    assertThat(response.getStatus()).isEqualTo("DELIVERED");
    assertThat(response.getDeviceId()).isEqualTo(DEVICE_ID);
    assertThat(response.getConversationId()).isEqualTo(CONVERSATION_ID);
  }

  @Test
  void postReceipt_validRead_returns201() throws Exception {
    Receipt saved = createReceipt(Receipt.ReceiptStatus.READ);
    when(receiptService.postReceipt(
        eq(DEVICE_ID), eq(CONVERSATION_ID), eq(MESSAGE_SEQ),
        eq(Receipt.ReceiptStatus.READ), eq(CLIENT_MESSAGE_ID),
        eq(USER_ID), eq(CORRELATION_ID)))
        .thenReturn(new ReceiptResult(saved, true, false));

    MvcResult result = mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/receipts")
        .contentType(MediaType.APPLICATION_JSON)
        .header("X-User-Id", USER_ID.toString())
        .header("X-Device-Id", DEVICE_ID.toString())
        .header("X-Correlation-ID", CORRELATION_ID)
        .content(objectMapper.writeValueAsString(createReceiptRequest("READ"))))
        .andExpect(MockMvcResultMatchers.status().isCreated())
        .andReturn();

    ReceiptResponse response = objectMapper.readValue(
        result.getResponse().getContentAsString(), ReceiptResponse.class);
    assertThat(response.getStatus()).isEqualTo("READ");
  }

  @Test
  void postReceipt_idempotentReplay_returns200() throws Exception {
    Receipt existing = createReceipt(Receipt.ReceiptStatus.DELIVERED);
    when(receiptService.postReceipt(
        eq(DEVICE_ID), eq(CONVERSATION_ID), eq(MESSAGE_SEQ),
        eq(Receipt.ReceiptStatus.DELIVERED), eq(CLIENT_MESSAGE_ID),
        eq(USER_ID), eq(CORRELATION_ID)))
        .thenReturn(new ReceiptResult(existing, false, false));

    MvcResult result = mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/receipts")
        .contentType(MediaType.APPLICATION_JSON)
        .header("X-User-Id", USER_ID.toString())
        .header("X-Device-Id", DEVICE_ID.toString())
        .header("X-Correlation-ID", CORRELATION_ID)
        .content(objectMapper.writeValueAsString(createReceiptRequest("DELIVERED"))))
        .andExpect(MockMvcResultMatchers.status().isOk())
        .andReturn();

    ReceiptResponse response = objectMapper.readValue(
        result.getResponse().getContentAsString(), ReceiptResponse.class);
    assertThat(response.getStatus()).isEqualTo("DELIVERED");
  }

  @Test
  void postReceipt_missingDeviceIdHeader_returns400() throws Exception {
    mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/receipts")
        .contentType(MediaType.APPLICATION_JSON)
        .header("X-User-Id", USER_ID.toString())
        .content(objectMapper.writeValueAsString(createReceiptRequest("DELIVERED"))))
        .andExpect(MockMvcResultMatchers.status().isBadRequest());
  }

  @Test
  void postReceipt_missingConversationId_returns400() throws Exception {
    ReceiptRequest request = new ReceiptRequest();
    request.setMessageSeq(MESSAGE_SEQ);
    request.setStatus("DELIVERED");
    request.setClientMessageId(CLIENT_MESSAGE_ID);

    mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/receipts")
        .contentType(MediaType.APPLICATION_JSON)
        .header("X-User-Id", USER_ID.toString())
        .header("X-Device-Id", DEVICE_ID.toString())
        .content(objectMapper.writeValueAsString(request)))
        .andExpect(MockMvcResultMatchers.status().isBadRequest());
  }

  @Test
  void postReceipt_missingMessageSeq_returns400() throws Exception {
    ReceiptRequest request = new ReceiptRequest();
    request.setConversationId(CONVERSATION_ID);
    request.setStatus("DELIVERED");
    request.setClientMessageId(CLIENT_MESSAGE_ID);

    mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/receipts")
        .contentType(MediaType.APPLICATION_JSON)
        .header("X-User-Id", USER_ID.toString())
        .header("X-Device-Id", DEVICE_ID.toString())
        .content(objectMapper.writeValueAsString(request)))
        .andExpect(MockMvcResultMatchers.status().isBadRequest());
  }

  @Test
  void postReceipt_missingStatus_returns400() throws Exception {
    ReceiptRequest request = new ReceiptRequest();
    request.setConversationId(CONVERSATION_ID);
    request.setMessageSeq(MESSAGE_SEQ);
    request.setClientMessageId(CLIENT_MESSAGE_ID);

    mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/receipts")
        .contentType(MediaType.APPLICATION_JSON)
        .header("X-User-Id", USER_ID.toString())
        .header("X-Device-Id", DEVICE_ID.toString())
        .content(objectMapper.writeValueAsString(request)))
        .andExpect(MockMvcResultMatchers.status().isBadRequest());
  }

  @Test
  void postReceipt_missingClientMessageId_returns400() throws Exception {
    ReceiptRequest request = new ReceiptRequest();
    request.setConversationId(CONVERSATION_ID);
    request.setMessageSeq(MESSAGE_SEQ);
    request.setStatus("DELIVERED");

    mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/receipts")
        .contentType(MediaType.APPLICATION_JSON)
        .header("X-User-Id", USER_ID.toString())
        .header("X-Device-Id", DEVICE_ID.toString())
        .content(objectMapper.writeValueAsString(request)))
        .andExpect(MockMvcResultMatchers.status().isBadRequest());
  }

  @Test
  void postReceipt_invalidStatus_returns400() throws Exception {
    mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/receipts")
        .contentType(MediaType.APPLICATION_JSON)
        .header("X-User-Id", USER_ID.toString())
        .header("X-Device-Id", DEVICE_ID.toString())
        .content(objectMapper.writeValueAsString(createReceiptRequest("INVALID"))))
        .andExpect(MockMvcResultMatchers.status().isBadRequest());
  }

  @Test
  void postReceipt_pendingStatus_returns400() throws Exception {
    doThrow(new RequestRejectedException(
        400, "invalid-receipt-status", "Cannot post PENDING receipt", null))
        .when(receiptService).postReceipt(any(), any(), any(), any(), any(), any(), any());

    mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/receipts")
        .contentType(MediaType.APPLICATION_JSON)
        .header("X-User-Id", USER_ID.toString())
        .header("X-Device-Id", DEVICE_ID.toString())
        .content(objectMapper.writeValueAsString(createReceiptRequest("PENDING"))))
        .andExpect(MockMvcResultMatchers.status().isBadRequest());
  }

  @Test
  void getMessageStatus_sender_returns200() throws Exception {
    final UUID senderId = UUID.fromString("00000000-0000-4000-8000-000000000022");
    final UUID recipientId = UUID.fromString("00000000-0000-4000-8000-000000000033");

    MessageStatusResponse response = new MessageStatusResponse();
    response.setConversationId(CONVERSATION_ID);
    response.setMessageSeq(MESSAGE_SEQ);

    MessageStatusResponse.RecipientStatus recipient = new MessageStatusResponse.RecipientStatus();
    recipient.setUserId(recipientId);
    recipient.setUserStatus("DELIVERED");

    MessageStatusResponse.DeviceStatus deviceStatus = new MessageStatusResponse.DeviceStatus();
    deviceStatus.setDeviceId(DEVICE_ID);
    deviceStatus.setStatus("DELIVERED");
    recipient.setDeviceStatuses(List.of(deviceStatus));

    response.setRecipients(List.of(recipient));

    when(receiptService.getMessageStatus(CONVERSATION_ID, MESSAGE_SEQ, senderId))
        .thenReturn(response);

    MvcResult result = mockMvc.perform(MockMvcRequestBuilders.get(
        "/api/v1/messages/{conversationId}/{seq}/status", CONVERSATION_ID, MESSAGE_SEQ)
        .header("X-User-Id", senderId.toString())
        .header("X-Correlation-ID", CORRELATION_ID))
        .andExpect(MockMvcResultMatchers.status().isOk())
        .andReturn();

    MessageStatusResponse parsed = objectMapper.readValue(
        result.getResponse().getContentAsString(), MessageStatusResponse.class);
    assertThat(parsed.getConversationId()).isEqualTo(CONVERSATION_ID);
    assertThat(parsed.getMessageSeq()).isEqualTo(MESSAGE_SEQ);
    assertThat(parsed.getRecipients()).hasSize(1);
  }

  @Test
  void getMessageStatus_nonSender_returns403() throws Exception {
    final UUID nonSender = UUID.fromString("00000000-0000-4000-8000-000000000044");

    when(receiptService.getMessageStatus(CONVERSATION_ID, MESSAGE_SEQ, nonSender))
        .thenThrow(new RequestRejectedException(
            403, "forbidden", "Only the sender can read message status", null));

    mockMvc.perform(MockMvcRequestBuilders.get(
        "/api/v1/messages/{conversationId}/{seq}/status", CONVERSATION_ID, MESSAGE_SEQ)
        .header("X-User-Id", nonSender.toString()))
        .andExpect(MockMvcResultMatchers.status().isForbidden());
  }
}