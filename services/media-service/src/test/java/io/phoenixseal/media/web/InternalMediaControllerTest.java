package io.phoenixseal.media.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.common.web.GlobalProblemHandler;
import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.media.service.InternalMediaResponse;
import io.phoenixseal.media.service.MediaService;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InternalMediaControllerTest {

  private static final UUID MEDIA_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000901");
  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final UUID UPLOADER_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000011");

  private MediaService mediaService;
  private MockMvc mockMvc;
  private final ObjectMapper objectMapper = new ObjectMapper();

  @BeforeEach
  void setUp() {
    mediaService = mock(MediaService.class);
    mockMvc =
        MockMvcBuilders.standaloneSetup(new InternalMediaController(mediaService))
            .setControllerAdvice(new GlobalProblemHandler())
            .build();
  }

  @Test
  void metadataReturnsConfirmedAttachmentForInternalRequester() throws Exception {
    when(mediaService.getConfirmedMedia(MEDIA_ID))
        .thenReturn(
            new InternalMediaResponse(
                MEDIA_ID, CONVERSATION_ID, UPLOADER_ID, 2048L, "CONFIRMED"));

    MvcResult result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.get("/internal/media/{mediaId}", MEDIA_ID)
                    .header("X-Internal-Requester", "message-service"))
            .andExpect(MockMvcResultMatchers.status().isOk())
            .andReturn();

    JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
    assertThat(json.get("mediaId").asText()).isEqualTo(MEDIA_ID.toString());
    assertThat(json.get("conversationId").asText()).isEqualTo(CONVERSATION_ID.toString());
    assertThat(json.get("uploaderId").asText()).isEqualTo(UPLOADER_ID.toString());
    assertThat(json.get("sizeBytes").asLong()).isEqualTo(2048L);
    assertThat(json.get("status").asText()).isEqualTo("CONFIRMED");
  }

  @Test
  void metadataWithoutRequesterHeaderReturns400() throws Exception {
    MvcResult result =
        mockMvc
            .perform(MockMvcRequestBuilders.get("/internal/media/{mediaId}", MEDIA_ID))
            .andExpect(MockMvcResultMatchers.status().isBadRequest())
            .andReturn();

    JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
    assertThat(json.get("code").asText()).isEqualTo("validation-failed");
    assertThat(json.get("errors").get(0).get("pointer").asText())
        .isEqualTo("/header/X-Internal-Requester");
    verify(mediaService, never()).getConfirmedMedia(MEDIA_ID);
  }

  @Test
  void metadataUnknownOrUnconfirmedReturns404() throws Exception {
    when(mediaService.getConfirmedMedia(MEDIA_ID))
        .thenThrow(new RequestRejectedException(404, "not-found", "Unknown media", null));

    mockMvc
        .perform(
            MockMvcRequestBuilders.get("/internal/media/{mediaId}", MEDIA_ID)
                .header("X-Internal-Requester", "message-service"))
        .andExpect(MockMvcResultMatchers.status().isNotFound());
  }

  @Test
  void deleteBlobDelegatesAndReturns204() throws Exception {
    mockMvc
        .perform(
            MockMvcRequestBuilders.delete("/internal/media/{mediaId}", MEDIA_ID)
                .header("X-Internal-Requester", "message-service"))
        .andExpect(MockMvcResultMatchers.status().isNoContent());
    verify(mediaService).deleteBlob(MEDIA_ID);
  }

  @Test
  void deleteBlobWithoutRequesterHeaderReturns400AndDoesNotDelete() throws Exception {
    mockMvc
        .perform(MockMvcRequestBuilders.delete("/internal/media/{mediaId}", MEDIA_ID))
        .andExpect(MockMvcResultMatchers.status().isBadRequest());
    verify(mediaService, never()).deleteBlob(MEDIA_ID);
  }

  @Test
  void deleteBlobStorageFailureReturns503() throws Exception {
    doThrow(new RequestRejectedException(503, "service-unavailable", "Storage down", null))
        .when(mediaService)
        .deleteBlob(MEDIA_ID);

    mockMvc
        .perform(
            MockMvcRequestBuilders.delete("/internal/media/{mediaId}", MEDIA_ID)
                .header("X-Internal-Requester", "message-service"))
        .andExpect(MockMvcResultMatchers.status().isServiceUnavailable());
  }
}
