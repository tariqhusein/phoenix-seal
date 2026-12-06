package io.phoenixseal.key.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.contracts.key.KeyBundlePublishRequest;
import io.phoenixseal.contracts.key.KeyBundleResponse;
import io.phoenixseal.key.service.KeyBundleService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;

class KeyBundleControllerTest {

  private KeyBundleService keyBundleService;
  private KeyBundleController controller;
  private HttpServletRequest httpRequest;

  private static final UUID USER_ID = UUID.fromString("9d2e4c1b-3a5f-4e6d-8b7c-1a2b3c4d5e6f");
  private static final UUID DEVICE_ID = UUID.fromString("5b1d9e38-4c2a-4f77-bb1e-2c3d4e5f6a7b");

  @BeforeEach
  void setUp() {
    keyBundleService = mock(KeyBundleService.class);
    controller = new KeyBundleController(keyBundleService);
    httpRequest = mock(HttpServletRequest.class);
  }

  @Test
  void publishValidRequestReturns204() {
    when(httpRequest.getAttribute("phoenixseal.sub")).thenReturn(USER_ID.toString());

    ResponseEntity<Void> response =
        controller.publish(USER_ID, DEVICE_ID, validRequest(), httpRequest);

    assertThat(response.getStatusCode().value()).isEqualTo(204);
    verify(keyBundleService)
        .publish(eq(USER_ID), eq(DEVICE_ID), any(KeyBundlePublishRequest.class));
  }

  @Test
  void publishWithMismatchedSubReturns403() {
    UUID otherUser = UUID.randomUUID();
    when(httpRequest.getAttribute("phoenixseal.sub")).thenReturn(otherUser.toString());

    assertThatThrownBy(() -> controller.publish(USER_ID, DEVICE_ID, validRequest(), httpRequest))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(403);
    verify(keyBundleService, never())
        .publish(any(), any(), any());
  }

  @Test
  void publishWithNullSubReturns403() {
    when(httpRequest.getAttribute("phoenixseal.sub")).thenReturn(null);

    assertThatThrownBy(() -> controller.publish(USER_ID, DEVICE_ID, validRequest(), httpRequest))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(403);
  }

  @Test
  void publishWithInvalidSubFormatReturns403() {
    when(httpRequest.getAttribute("phoenixseal.sub")).thenReturn("not-a-uuid");

    assertThatThrownBy(() -> controller.publish(USER_ID, DEVICE_ID, validRequest(), httpRequest))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(403);
  }

  @Test
  void fetchReturnsResponseFromService() {
    KeyBundleResponse expectedResponse = new KeyBundleResponse();
    expectedResponse.setUserId(USER_ID);
    expectedResponse.setDevices(List.of());
    when(keyBundleService.fetch(USER_ID)).thenReturn(expectedResponse);

    KeyBundleResponse response = controller.fetch(USER_ID);

    assertThat(response).isSameAs(expectedResponse);
    verify(keyBundleService).fetch(USER_ID);
  }

  private KeyBundlePublishRequest validRequest() {
    KeyBundlePublishRequest request = new KeyBundlePublishRequest();
    request.setRegistrationId(1234);
    request.setIdentityKey("lSfuaoAUbm0v1SqOTYpDAyHtWafETHmCR//1lvgoyjQ=");
    request.setSignatureScheme("xeddsa");
    io.phoenixseal.contracts.key.SignedPreKeyView spk =
        new io.phoenixseal.contracts.key.SignedPreKeyView();
    spk.setKeyId(7);
    spk.setPublicKey("WHRpPgIjsSz4GnIcs7jKwVUuALbUfnL0X3dZLyW05BI=");
    spk.setSignature(
        "PTgo2od/K8uXFTdCtYAMugeFBSUMyLdvIU5BnlX1nCi9k9ilPGhj/2cVIWqKJyAZaLX70a"
            + "BDD3Ogr1tTGX9XAA==");
    request.setSignedPreKey(spk);
    return request;
  }
}