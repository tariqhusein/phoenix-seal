package io.phoenixseal.key.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.contracts.key.KeyBundlePublishRequest;
import io.phoenixseal.contracts.key.OneTimePreKeyView;
import io.phoenixseal.contracts.key.SignedPreKeyView;
import io.phoenixseal.contracts.problem.ProblemField;
import io.phoenixseal.key.crypto.XEdDsaVerifier;
import io.phoenixseal.key.domain.DeviceKeys;
import io.phoenixseal.key.domain.SignedPreKey;
import io.phoenixseal.key.repository.DeviceKeysRepository;
import io.phoenixseal.key.repository.SignedPreKeyRepository;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

class KeyBundleServiceTest {

  private DeviceKeysRepository deviceKeysRepository;
  private SignedPreKeyRepository signedPreKeyRepository;
  private JdbcTemplate jdbcTemplate;
  private XEdDsaVerifier verifier;
  private KeyBundleService service;

  private static final UUID USER_ID = UUID.fromString("9d2e4c1b-3a5f-4e6d-8b7c-1a2b3c4d5e6f");
  private static final UUID DEVICE_ID = UUID.fromString("5b1d9e38-4c2a-4f77-bb1e-2c3d4e5f6a7b");
  private static final String IDENTITY_KEY = "lSfuaoAUbm0v1SqOTYpDAyHtWafETHmCR//1lvgoyjQ=";
  private static final String SIGNED_PUBLIC_KEY = "WHRpPgIjsSz4GnIcs7jKwVUuALbUfnL0X3dZLyW05BI=";
  private static final String SIGNATURE =
      "PTgo2od/K8uXFTdCtYAMugeFBSUMyLdvIU5BnlX1nCi9k9ilPGhj/2cVIWqKJyAZaLX70a"
          + "BDD3Ogr1tTGX9XAA==";

  @BeforeEach
  void setUp() {
    deviceKeysRepository = mock(DeviceKeysRepository.class);
    signedPreKeyRepository = mock(SignedPreKeyRepository.class);
    jdbcTemplate = mock(JdbcTemplate.class);
    verifier = mock(XEdDsaVerifier.class);
    service = new KeyBundleService(
        deviceKeysRepository, signedPreKeyRepository, jdbcTemplate, verifier);
  }

  private KeyBundlePublishRequest validRequest() {
    KeyBundlePublishRequest request = new KeyBundlePublishRequest();
    request.setRegistrationId(1234);
    request.setIdentityKey(IDENTITY_KEY);
    request.setSignatureScheme("xeddsa");
    SignedPreKeyView spk = new SignedPreKeyView();
    spk.setKeyId(7);
    spk.setPublicKey(SIGNED_PUBLIC_KEY);
    spk.setSignature(SIGNATURE);
    request.setSignedPreKey(spk);
    return request;
  }

  @Test
  void publishValidRequestSavesDeviceKeysAndSignedPreKey() {
    when(deviceKeysRepository.findById(DEVICE_ID)).thenReturn(Optional.empty());
    when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), eq(DEVICE_ID))).thenReturn(0L);

    service.publish(USER_ID, DEVICE_ID, validRequest());

    ArgumentCaptor<DeviceKeys> deviceKeysCaptor = ArgumentCaptor.forClass(DeviceKeys.class);
    verify(deviceKeysRepository).saveAndFlush(deviceKeysCaptor.capture());
    DeviceKeys savedKeys = deviceKeysCaptor.getValue();
    assertThat(savedKeys.getDeviceId()).isEqualTo(DEVICE_ID);
    assertThat(savedKeys.getUserId()).isEqualTo(USER_ID);
    assertThat(savedKeys.getRegistrationId()).isEqualTo(1234);
    assertThat(savedKeys.getIdentityKey()).isEqualTo(Base64.getDecoder().decode(IDENTITY_KEY));
    assertThat(savedKeys.getSignatureScheme()).isEqualTo("xeddsa");

    ArgumentCaptor<SignedPreKey> signedPreKeyCaptor = ArgumentCaptor.forClass(SignedPreKey.class);
    verify(signedPreKeyRepository).save(signedPreKeyCaptor.capture());
    SignedPreKey savedSpk = signedPreKeyCaptor.getValue();
    assertThat(savedSpk.getDeviceId()).isEqualTo(DEVICE_ID);
    assertThat(savedSpk.getKeyId()).isEqualTo(7);
    assertThat(savedSpk.getPublicKey()).isEqualTo(Base64.getDecoder().decode(SIGNED_PUBLIC_KEY));
    assertThat(savedSpk.getSignature()).isEqualTo(Base64.getDecoder().decode(SIGNATURE));

    verify(verifier).verify(validRequest());
  }

  @Test
  void publishWithOneTimePreKeysSavesThem() {
    when(deviceKeysRepository.findById(DEVICE_ID)).thenReturn(Optional.empty());
    when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), eq(DEVICE_ID))).thenReturn(0L);

    final KeyBundlePublishRequest request = validRequest();
    OneTimePreKeyView otp1 = new OneTimePreKeyView();
    otp1.setKeyId(100);
    otp1.setPublicKey("WHRpPgIjsSz4GnIcs7jKwVUuALbUfnL0X3dZLyW05BI=");
    OneTimePreKeyView otp2 = new OneTimePreKeyView();
    otp2.setKeyId(101);
    otp2.setPublicKey("XHRpPgIjsSz4GnIcs7jKwVUuALbUfnL0X3dZLyW05BI=");
    request.setOneTimePreKeys(List.of(otp1, otp2));

    service.publish(USER_ID, DEVICE_ID, request);

    verify(jdbcTemplate).update(
        anyString(),
        eq(DEVICE_ID),
        eq(100),
        eq(Base64.getDecoder().decode("WHRpPgIjsSz4GnIcs7jKwVUuALbUfnL0X3dZLyW05BI=")));
    verify(jdbcTemplate).update(
        anyString(),
        eq(DEVICE_ID),
        eq(101),
        eq(Base64.getDecoder().decode("XHRpPgIjsSz4GnIcs7jKwVUuALbUfnL0X3dZLyW05BI=")));
  }

  @Test
  void publishExistingDeviceOwnedBySameUserUpdates() {
    DeviceKeys existing = new DeviceKeys();
    existing.setDeviceId(DEVICE_ID);
    existing.setUserId(USER_ID);
    existing.setRegistrationId(1111);
    existing.setIdentityKey(Base64.getDecoder().decode(IDENTITY_KEY));
    existing.setSignatureScheme("xeddsa");
    existing.setCreatedAt(Instant.now().minusSeconds(100));
    existing.setUpdatedAt(Instant.now().minusSeconds(100));
    when(deviceKeysRepository.findById(DEVICE_ID)).thenReturn(Optional.of(existing));
    when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), eq(DEVICE_ID))).thenReturn(0L);

    service.publish(USER_ID, DEVICE_ID, validRequest());

    ArgumentCaptor<DeviceKeys> captor = ArgumentCaptor.forClass(DeviceKeys.class);
    verify(deviceKeysRepository).saveAndFlush(captor.capture());
    DeviceKeys saved = captor.getValue();
    assertThat(saved.getDeviceId()).isEqualTo(DEVICE_ID);
    assertThat(saved.getUserId()).isEqualTo(USER_ID);
    assertThat(saved.getRegistrationId()).isEqualTo(1234);
    verify(signedPreKeyRepository).save(any());
  }

  @Test
  void publishExistingDeviceOwnedByAnotherUserThrows403() {
    DeviceKeys existing = new DeviceKeys();
    existing.setDeviceId(DEVICE_ID);
    existing.setUserId(UUID.randomUUID()); // Different user
    when(deviceKeysRepository.findById(DEVICE_ID)).thenReturn(Optional.of(existing));

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, validRequest()))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(403);
    verify(deviceKeysRepository, never()).save(any());
    verify(signedPreKeyRepository, never()).save(any());
  }

  @Test
  void publishInvalidRegistrationIdThrows400() {
    KeyBundlePublishRequest request = validRequest();
    request.setRegistrationId(0);

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, request))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void publishRegistrationIdTooHighThrows400() {
    KeyBundlePublishRequest request = validRequest();
    request.setRegistrationId(16384);

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, request))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void publishMissingIdentityKeyThrows400() {
    KeyBundlePublishRequest request = validRequest();
    request.setIdentityKey(null);

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, request))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void publishIdentityKeyWrongLengthThrows400() {
    KeyBundlePublishRequest request = validRequest();
    request.setIdentityKey(
        Base64.getEncoder().encodeToString(new byte[16])); // 16 bytes instead of 32

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, request))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void publishMissingSignatureSchemeThrows400() {
    KeyBundlePublishRequest request = validRequest();
    request.setSignatureScheme(null);

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, request))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void publishInvalidSignatureSchemeThrows400() {
    KeyBundlePublishRequest request = validRequest();
    request.setSignatureScheme("ed25519");

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, request))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void publishMissingSignedPreKeyThrows400() {
    KeyBundlePublishRequest request = validRequest();
    request.setSignedPreKey(null);

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, request))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void publishSignedPreKeyInvalidKeyIdThrows400() {
    KeyBundlePublishRequest request = validRequest();
    request.getSignedPreKey().setKeyId(-1);

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, request))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void publishSignedPreKeyMissingPublicKeyThrows400() {
    KeyBundlePublishRequest request = validRequest();
    request.getSignedPreKey().setPublicKey(null);

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, request))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void publishSignedPreKeyPublicKeyWrongLengthThrows400() {
    KeyBundlePublishRequest request = validRequest();
    request.getSignedPreKey().setPublicKey(Base64.getEncoder().encodeToString(new byte[16]));

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, request))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void publishSignedPreKeyMissingSignatureThrows400() {
    KeyBundlePublishRequest request = validRequest();
    request.getSignedPreKey().setSignature(null);

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, request))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void publishSignedPreKeySignatureWrongLengthThrows400() {
    KeyBundlePublishRequest request = validRequest();
    request.getSignedPreKey().setSignature(
        Base64.getEncoder().encodeToString(new byte[32])); // 32 instead of 64

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, request))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void publishTooManyOneTimePreKeysThrows400() {
    KeyBundlePublishRequest request = validRequest();
    List<OneTimePreKeyView> preKeys = new java.util.ArrayList<>();
    for (int i = 0; i < 101; i++) {
      OneTimePreKeyView otp = new OneTimePreKeyView();
      otp.setKeyId(i);
      otp.setPublicKey("WHRpPgIjsSz4GnIcs7jKwVUuALbUfnL0X3dZLyW05BI=");
      preKeys.add(otp);
    }
    request.setOneTimePreKeys(preKeys);

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, request))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void publishOneTimePreKeyInvalidKeyIdThrows400() {
    KeyBundlePublishRequest request = validRequest();
    OneTimePreKeyView otp = new OneTimePreKeyView();
    otp.setKeyId(-1);
    otp.setPublicKey("WHRpPgIjsSz4GnIcs7jKwVUuALbUfnL0X3dZLyW05BI=");
    request.setOneTimePreKeys(List.of(otp));

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, request))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void publishOneTimePreKeyMissingPublicKeyThrows400() {
    KeyBundlePublishRequest request = validRequest();
    OneTimePreKeyView otp = new OneTimePreKeyView();
    otp.setKeyId(100);
    otp.setPublicKey(null);
    request.setOneTimePreKeys(List.of(otp));

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, request))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void publishOneTimePreKeyPublicKeyWrongLengthThrows400() {
    KeyBundlePublishRequest request = validRequest();
    OneTimePreKeyView otp = new OneTimePreKeyView();
    otp.setKeyId(100);
    otp.setPublicKey(Base64.getEncoder().encodeToString(new byte[16]));
    request.setOneTimePreKeys(List.of(otp));

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, request))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void publishTooManyUnusedOneTimePreKeysThrows400() {
    when(deviceKeysRepository.findById(DEVICE_ID)).thenReturn(Optional.empty());
    when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), eq(DEVICE_ID))).thenReturn(201L);

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, validRequest()))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void publishVerifierThrowsIsPropagated() {
    when(deviceKeysRepository.findById(DEVICE_ID)).thenReturn(Optional.empty());
    when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), eq(DEVICE_ID))).thenReturn(0L);
    doThrow(new RequestRejectedException(400, "validation-failed", "bad signature", List.of()))
        .when(verifier).verify(validRequest());

    assertThatThrownBy(() -> service.publish(USER_ID, DEVICE_ID, validRequest()))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void fetchEmptyListWhenNoDevices() {
    when(deviceKeysRepository.findByUserId(USER_ID)).thenReturn(List.of());

    var response = service.fetch(USER_ID);

    assertThat(response.getUserId()).isEqualTo(USER_ID);
    assertThat(response.getDevices()).isEmpty();
  }

  @Test
  void fetchReturnsBundlesForAllDevices() {
    DeviceKeys dk1 = new DeviceKeys();
    dk1.setDeviceId(UUID.fromString("5b1d9e38-4c2a-4f77-bb1e-2c3d4e5f6a7b"));
    dk1.setUserId(USER_ID);
    dk1.setRegistrationId(1234);
    dk1.setIdentityKey(Base64.getDecoder().decode(IDENTITY_KEY));
    dk1.setSignatureScheme("xeddsa");
    dk1.setCreatedAt(Instant.now());
    dk1.setUpdatedAt(Instant.now());

    DeviceKeys dk2 = new DeviceKeys();
    dk2.setDeviceId(UUID.fromString("6c2e0f49-5d3b-5f88-cc2f-3d4e5f6a7b8c"));
    dk2.setUserId(USER_ID);
    dk2.setRegistrationId(5678);
    dk2.setIdentityKey(Base64.getDecoder().decode(IDENTITY_KEY));
    dk2.setSignatureScheme("xeddsa");
    dk2.setCreatedAt(Instant.now());
    dk2.setUpdatedAt(Instant.now());

    when(deviceKeysRepository.findByUserId(USER_ID)).thenReturn(List.of(dk1, dk2));
    when(signedPreKeyRepository.findTopByDeviceIdOrderByKeyIdDesc(dk1.getDeviceId()))
        .thenReturn(null);
    when(signedPreKeyRepository.findTopByDeviceIdOrderByKeyIdDesc(dk2.getDeviceId()))
        .thenReturn(null);
    when(jdbcTemplate.queryForMap(anyString(), eq(dk1.getDeviceId())))
        .thenThrow(new org.springframework.dao.EmptyResultDataAccessException(1));
    when(jdbcTemplate.queryForMap(anyString(), eq(dk2.getDeviceId())))
        .thenThrow(new org.springframework.dao.EmptyResultDataAccessException(1));

    var response = service.fetch(USER_ID);

    assertThat(response.getDevices()).hasSize(2);
  }

  @Test
  void fetchConsumesOneTimePreKey() {
    DeviceKeys dk = new DeviceKeys();
    dk.setDeviceId(DEVICE_ID);
    dk.setUserId(USER_ID);
    dk.setRegistrationId(1234);
    dk.setIdentityKey(Base64.getDecoder().decode(IDENTITY_KEY));
    dk.setSignatureScheme("xeddsa");
    dk.setCreatedAt(Instant.now());
    dk.setUpdatedAt(Instant.now());

    SignedPreKey spk = new SignedPreKey();
    spk.setDeviceId(DEVICE_ID);
    spk.setKeyId(7);
    spk.setPublicKey(Base64.getDecoder().decode(SIGNED_PUBLIC_KEY));
    spk.setSignature(Base64.getDecoder().decode(SIGNATURE));
    spk.setCreatedAt(Instant.now());

    when(deviceKeysRepository.findByUserId(USER_ID)).thenReturn(List.of(dk));
    when(signedPreKeyRepository.findTopByDeviceIdOrderByKeyIdDesc(DEVICE_ID))
        .thenReturn(spk);
    String otpPublicKey = "WHRpPgIjsSz4GnIcs7jKwVUuALbUfnL0X3dZLyW05BI=";
    when(jdbcTemplate.queryForMap(anyString(), eq(DEVICE_ID)))
        .thenReturn(Map.of(
            "key_id", 100,
            "public_key", Base64.getDecoder().decode(otpPublicKey)));

    var response = service.fetch(USER_ID);

    assertThat(response.getDevices()).hasSize(1);
    assertThat(response.getDevices().get(0).getOneTimePreKey()).isNotNull();
    assertThat(response.getDevices().get(0).getOneTimePreKey().getKeyId()).isEqualTo(100);
    verify(jdbcTemplate).update(
        anyString(),
        eq(DEVICE_ID),
        eq(100));
  }

  @Test
  void fetchNoOneTimePreKeyWhenNoneAvailable() {
    DeviceKeys dk = new DeviceKeys();
    dk.setDeviceId(DEVICE_ID);
    dk.setUserId(USER_ID);
    dk.setRegistrationId(1234);
    dk.setIdentityKey(Base64.getDecoder().decode(IDENTITY_KEY));
    dk.setSignatureScheme("xeddsa");
    dk.setCreatedAt(Instant.now());
    dk.setUpdatedAt(Instant.now());

    when(deviceKeysRepository.findByUserId(USER_ID)).thenReturn(List.of(dk));
    when(signedPreKeyRepository.findTopByDeviceIdOrderByKeyIdDesc(DEVICE_ID))
        .thenReturn(null);
    when(jdbcTemplate.queryForMap(anyString(), eq(DEVICE_ID)))
        .thenThrow(new org.springframework.dao.EmptyResultDataAccessException(1));

    var response = service.fetch(USER_ID);

    assertThat(response.getDevices()).hasSize(1);
    assertThat(response.getDevices().get(0).getOneTimePreKey()).isNull();
  }
}