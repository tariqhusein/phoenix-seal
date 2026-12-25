package io.phoenixseal.media.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.common.web.GlobalProblemHandler;
import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.media.service.MediaConfirmationResponse;
import io.phoenixseal.media.service.MediaDownloadResponse;
import io.phoenixseal.media.service.MediaService;
import io.phoenixseal.media.service.MediaUploadRequest;
import io.phoenixseal.media.service.MediaUploadResponse;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class MediaControllerTest {

  private static final UUID MEDIA_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000901");
  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final UUID USER_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000011");

  private MediaService mediaService;
  private MockMvc mockMvc;
  private final ObjectMapper objectMapper = new ObjectMapper();

  @BeforeEach
  void setUp() {
    mediaService = mock(MediaService.class);
    mockMvc =
        MockMvcBuilders.standaloneSetup(new MediaController(mediaService))
            .setControllerAdvice(new GlobalProblemHandler())
            .build();
  }

  @Test
  void uploadReturns201WithPresignedPutUrl() throws Exception {
    when(mediaService.generateUploadUrl(any(MediaUploadRequest.class), eq(USER_ID)))
        .thenReturn(new MediaUploadResponse(MEDIA_ID, "http://minio/put", 120L));
    String body =
        "{\"conversationId\":\""
            + CONVERSATION_ID
            + "\",\"sizeBytes\":2048}";

    MvcResult result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.post("/api/v1/media/upload")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-User-Id", USER_ID.toString())
                    .content(body))
            .andExpect(MockMvcResultMatchers.status().isCreated())
            .andReturn();

    JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
    assertThat(json.get("mediaId").asText()).isEqualTo(MEDIA_ID.toString());
    assertThat(json.get("presignedUrl").asText()).isEqualTo("http://minio/put");
    assertThat(json.get("ttlSeconds").asLong()).isEqualTo(120L);

    ArgumentCaptor<MediaUploadRequest> captor =
        ArgumentCaptor.forClass(MediaUploadRequest.class);
    verify(mediaService).generateUploadUrl(captor.capture(), eq(USER_ID));
    assertThat(captor.getValue().getConversationId()).isEqualTo(CONVERSATION_ID);
    assertThat(captor.getValue().getSizeBytes()).isEqualTo(2048L);
  }

  @Test
  void uploadWithoutUserHeaderPassesNullToServiceForValidation() throws Exception {
    when(mediaService.generateUploadUrl(any(MediaUploadRequest.class), eq(null)))
        .thenThrow(
            new RequestRejectedException(
                400,
                "validation-failed",
                "The request body is not acceptable",
                java.util.List.of()));

    mockMvc
        .perform(
            MockMvcRequestBuilders.post("/api/v1/media/upload")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"conversationId\":\"" + CONVERSATION_ID + "\",\"sizeBytes\":1}"))
        .andExpect(MockMvcResultMatchers.status().isBadRequest());
  }

  @Test
  void uploadOversizeReturns400Problem() throws Exception {
    when(mediaService.generateUploadUrl(any(MediaUploadRequest.class), eq(USER_ID)))
        .thenThrow(
            new RequestRejectedException(
                400,
                "validation-failed",
                "The request body is not acceptable",
                java.util.List.of()));

    mockMvc
        .perform(
            MockMvcRequestBuilders.post("/api/v1/media/upload")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-User-Id", USER_ID.toString())
                .content("{\"conversationId\":\"" + CONVERSATION_ID + "\",\"sizeBytes\":99999999}"))
        .andExpect(MockMvcResultMatchers.status().isBadRequest())
        .andExpect(MockMvcResultMatchers.content().contentType("application/problem+json"));
  }

  @Test
  void uploadNonParticipantReturns403Problem() throws Exception {
    when(mediaService.generateUploadUrl(any(MediaUploadRequest.class), eq(USER_ID)))
        .thenThrow(
            new RequestRejectedException(
                403, "forbidden", "Caller is not a participant of the conversation", null));

    mockMvc
        .perform(
            MockMvcRequestBuilders.post("/api/v1/media/upload")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-User-Id", USER_ID.toString())
                .content("{\"conversationId\":\"" + CONVERSATION_ID + "\",\"sizeBytes\":1}"))
        .andExpect(MockMvcResultMatchers.status().isForbidden());
  }

  @Test
  void uploadStorageUnavailableReturns503Problem() throws Exception {
    when(mediaService.generateUploadUrl(any(MediaUploadRequest.class), eq(USER_ID)))
        .thenThrow(
            new RequestRejectedException(
                503, "service-unavailable", "Object storage is unavailable", null));

    mockMvc
        .perform(
            MockMvcRequestBuilders.post("/api/v1/media/upload")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-User-Id", USER_ID.toString())
                .content("{\"conversationId\":\"" + CONVERSATION_ID + "\",\"sizeBytes\":1}"))
        .andExpect(MockMvcResultMatchers.status().isServiceUnavailable());
  }

  @Test
  void confirmReturns200WithConfirmedStatus() throws Exception {
    when(mediaService.confirmUpload(MEDIA_ID, USER_ID))
        .thenReturn(new MediaConfirmationResponse(MEDIA_ID, "CONFIRMED", true));

    MvcResult result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.post("/api/v1/media/{mediaId}/confirm", MEDIA_ID)
                    .header("X-User-Id", USER_ID.toString()))
            .andExpect(MockMvcResultMatchers.status().isOk())
            .andReturn();

    JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
    assertThat(json.get("mediaId").asText()).isEqualTo(MEDIA_ID.toString());
    assertThat(json.get("status").asText()).isEqualTo("CONFIRMED");
    assertThat(json.get("confirmed").asBoolean()).isTrue();
    verify(mediaService).confirmUpload(MEDIA_ID, USER_ID);
  }

  @Test
  void confirmWithoutUserHeaderReturns400WithHeaderPointer() throws Exception {
    MvcResult result =
        mockMvc
            .perform(MockMvcRequestBuilders.post("/api/v1/media/{mediaId}/confirm", MEDIA_ID))
            .andExpect(MockMvcResultMatchers.status().isBadRequest())
            .andReturn();

    JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
    assertThat(json.get("code").asText()).isEqualTo("validation-failed");
    assertThat(json.get("errors").get(0).get("pointer").asText())
        .isEqualTo("/header/X-User-Id");
    verify(mediaService, org.mockito.Mockito.never()).confirmUpload(any(), any());
  }

  @Test
  void confirmUnknownOrNonOwnerReturns404WithUnknownMediaDetail() throws Exception {
    when(mediaService.confirmUpload(MEDIA_ID, USER_ID))
        .thenThrow(new RequestRejectedException(404, "not-found", "Unknown media", null));

    MvcResult result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.post("/api/v1/media/{mediaId}/confirm", MEDIA_ID)
                    .header("X-User-Id", USER_ID.toString()))
            .andExpect(MockMvcResultMatchers.status().isNotFound())
            .andReturn();

    JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
    assertThat(json.get("code").asText()).isEqualTo("not-found");
    assertThat(json.get("detail").asText()).isEqualTo("Unknown media");
  }

  @Test
  void downloadReturns200WithPresignedGetUrl() throws Exception {
    when(mediaService.generateDownloadUrl(MEDIA_ID, USER_ID))
        .thenReturn(new MediaDownloadResponse("http://minio/get", 60L));

    MvcResult result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.get("/api/v1/media/{mediaId}", MEDIA_ID)
                    .header("X-User-Id", USER_ID.toString()))
            .andExpect(MockMvcResultMatchers.status().isOk())
            .andReturn();

    JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
    assertThat(json.get("presignedUrl").asText()).isEqualTo("http://minio/get");
    assertThat(json.get("ttlSeconds").asLong()).isEqualTo(60L);
  }

  @Test
  void downloadWithoutUserHeaderReturns400() throws Exception {
    mockMvc
        .perform(MockMvcRequestBuilders.get("/api/v1/media/{mediaId}", MEDIA_ID))
        .andExpect(MockMvcResultMatchers.status().isBadRequest());
  }

  @Test
  void downloadNonParticipantReturns404() throws Exception {
    when(mediaService.generateDownloadUrl(MEDIA_ID, USER_ID))
        .thenThrow(new RequestRejectedException(404, "not-found", "Unknown media", null));

    mockMvc
        .perform(
            MockMvcRequestBuilders.get("/api/v1/media/{mediaId}", MEDIA_ID)
                .header("X-User-Id", USER_ID.toString()))
        .andExpect(MockMvcResultMatchers.status().isNotFound());
  }

  @Test
  void malformedMediaIdPathReturns400() throws Exception {
    mockMvc
        .perform(
            MockMvcRequestBuilders.get("/api/v1/media/not-a-uuid")
                .header("X-User-Id", USER_ID.toString()))
        .andExpect(MockMvcResultMatchers.status().isBadRequest());
  }

  @Test
  void malformedUserHeaderReturns400() throws Exception {
    mockMvc
        .perform(
            MockMvcRequestBuilders.get("/api/v1/media/{mediaId}", MEDIA_ID)
                .header("X-User-Id", "not-a-uuid"))
        .andExpect(MockMvcResultMatchers.status().isBadRequest());
    verify(mediaService, org.mockito.Mockito.never()).generateDownloadUrl(any(), any());
  }

  @Test
  void publicDeleteIsNotExposed() throws Exception {
    mockMvc
        .perform(
            MockMvcRequestBuilders.delete("/api/v1/media/{mediaId}", MEDIA_ID)
                .header("X-User-Id", USER_ID.toString()))
        .andExpect(MockMvcResultMatchers.status().isMethodNotAllowed());
    verify(mediaService, org.mockito.Mockito.never()).deleteBlob(any());
  }
}
