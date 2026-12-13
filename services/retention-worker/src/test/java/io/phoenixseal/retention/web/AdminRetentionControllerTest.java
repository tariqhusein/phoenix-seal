package io.phoenixseal.retention.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.phoenixseal.common.web.GlobalProblemHandler;
import io.phoenixseal.retention.service.RetentionRunManager;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AdminRetentionControllerTest {

  private RetentionRunManager runManager;
  private MockMvc mockMvc;

  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");

  @BeforeEach
  void setUp() {
    runManager = mock(RetentionRunManager.class);
    AdminRetentionController controller = new AdminRetentionController(runManager);
    mockMvc =
        MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new GlobalProblemHandler())
            .build();
  }

  @Test
  void run_scopedConversation_returns202WithRunId() throws Exception {
    when(runManager.submitRun(eq(CONVERSATION_ID), eq("manual"))).thenReturn("run-123");

    mockMvc
        .perform(
            MockMvcRequestBuilders.post("/admin/retention/run")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"conversationId\":\"" + CONVERSATION_ID + "\"}"))
        .andExpect(MockMvcResultMatchers.status().isAccepted())
        .andExpect(MockMvcResultMatchers.jsonPath("$.runId").value("run-123"))
        .andExpect(
            MockMvcResultMatchers.jsonPath("$.conversationId").value(CONVERSATION_ID.toString()))
        .andExpect(MockMvcResultMatchers.jsonPath("$.status").value("ACCEPTED"));
  }

  @Test
  void run_noConversationId_runsAll() throws Exception {
    when(runManager.submitRun(eq(null), eq("manual"))).thenReturn("run-456");

    mockMvc
        .perform(
            MockMvcRequestBuilders.post("/admin/retention/run")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(MockMvcResultMatchers.status().isAccepted())
        .andExpect(MockMvcResultMatchers.jsonPath("$.runId").value("run-456"));
  }

  @Test
  void run_malformedConversationId_returns400AndNeverSubmits() throws Exception {
    mockMvc
        .perform(
            MockMvcRequestBuilders.post("/admin/retention/run")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"conversationId\":\"not-a-uuid\"}"))
        .andExpect(MockMvcResultMatchers.status().isBadRequest());

    verify(runManager, never()).submitRun(any(), any());
  }

  @Test
  void run_malformedBody_returns400AndNeverSubmits() throws Exception {
    mockMvc
        .perform(
            MockMvcRequestBuilders.post("/admin/retention/run")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{not-json"))
        .andExpect(MockMvcResultMatchers.status().isBadRequest());

    verify(runManager, never()).submitRun(any(), any());
  }
}
