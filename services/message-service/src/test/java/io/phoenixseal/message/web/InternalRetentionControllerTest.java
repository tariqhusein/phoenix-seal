package io.phoenixseal.message.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.common.web.GlobalProblemHandler;
import io.phoenixseal.contracts.message.RetentionRunResult;
import io.phoenixseal.message.service.RetentionService;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InternalRetentionControllerTest {

  private RetentionService retentionService;
  private MockMvc mockMvc;
  private final ObjectMapper objectMapper = new ObjectMapper();

  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final String CORRELATION_ID = "0123456789abcdef0123456789abcdef";

  @BeforeEach
  void setUp() {
    retentionService = mock(RetentionService.class);
    InternalRetentionController controller = new InternalRetentionController(retentionService);
    mockMvc =
        MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new GlobalProblemHandler())
            .build();
  }

  @Test
  void run_scopedConversation_returnsCounts() throws Exception {
    RetentionRunResult result = new RetentionRunResult();
    result.setConversationId(CONVERSATION_ID);
    result.setDeletedCount(3);
    result.setFailedCount(0);
    when(retentionService.run(eq(CONVERSATION_ID), eq(CORRELATION_ID))).thenReturn(result);

    MvcResult mvcResult =
        mockMvc
            .perform(
                MockMvcRequestBuilders.post("/internal/retention/run")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Internal-Requester", "retention-worker")
                    .header("X-Correlation-ID", CORRELATION_ID)
                    .content("{\"conversationId\":\"" + CONVERSATION_ID + "\"}"))
            .andExpect(MockMvcResultMatchers.status().isOk())
            .andReturn();

    RetentionRunResult parsed =
        objectMapper.readValue(
            mvcResult.getResponse().getContentAsString(), RetentionRunResult.class);
    assertThat(parsed.getConversationId()).isEqualTo(CONVERSATION_ID);
    assertThat(parsed.getDeletedCount()).isEqualTo(3);
    assertThat(parsed.getFailedCount()).isZero();
  }

  @Test
  void run_noConversationId_runsAll() throws Exception {
    RetentionRunResult result = new RetentionRunResult();
    result.setDeletedCount(9);
    when(retentionService.run(eq(null), eq(CORRELATION_ID))).thenReturn(result);

    mockMvc
        .perform(
            MockMvcRequestBuilders.post("/internal/retention/run")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Internal-Requester", "retention-worker")
                .header("X-Correlation-ID", CORRELATION_ID)
                .content("{}"))
        .andExpect(MockMvcResultMatchers.status().isOk());
  }

  @Test
  void run_missingInternalRequesterHeader_returns400AndNeverRuns() throws Exception {
    mockMvc
        .perform(
            MockMvcRequestBuilders.post("/internal/retention/run")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Correlation-ID", CORRELATION_ID)
                .content("{}"))
        .andExpect(MockMvcResultMatchers.status().isBadRequest());

    verify(retentionService, never()).run(any(), any());
  }

  @Test
  void run_malformedConversationId_returns400AndNeverRuns() throws Exception {
    mockMvc
        .perform(
            MockMvcRequestBuilders.post("/internal/retention/run")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Internal-Requester", "retention-worker")
                .content("{\"conversationId\":\"not-a-uuid\"}"))
        .andExpect(MockMvcResultMatchers.status().isBadRequest());

    verify(retentionService, never()).run(any(), any());
  }
}
