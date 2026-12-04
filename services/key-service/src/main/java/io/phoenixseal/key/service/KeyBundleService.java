package io.phoenixseal.key.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.phoenixseal.contracts.key.KeyBundlePublishRequest;
import io.phoenixseal.contracts.key.OneTimePreKeyView;
import io.phoenixseal.contracts.key.SignedPreKeyView;
import io.phoenixseal.contracts.problem.ProblemField;
import io.phoenixseal.key.crypto.XEdDsaVerifier;
import io.phoenixseal.key.domain.DeviceKeys;
import io.phoenixseal.key.domain.SignedPreKey;
import io.phoenixseal.key.repository.DeviceKeysRepository;
import io.phoenixseal.key.repository.SignedPreKeyRepository;
import io.phoenixseal.common.web.RequestRejectedException;

@Service
public class KeyBundleService {

    private final DeviceKeysRepository deviceKeys;
    private final SignedPreKeyRepository signedPreKeys;
    private final JdbcTemplate jdbc;
    private final XEdDsaVerifier verifier;

    public KeyBundleService(DeviceKeysRepository deviceKeys, SignedPreKeyRepository signedPreKeys,
                            JdbcTemplate jdbc, XEdDsaVerifier verifier) {
        this.deviceKeys = deviceKeys;
        this.signedPreKeys = signedPreKeys;
        this.jdbc = jdbc;
        this.verifier = verifier;
    }

    @Transactional
    public void publish(UUID userId, UUID deviceId, KeyBundlePublishRequest request) {
        List<ProblemField> errors = validatePublish(request);
        if (!errors.isEmpty()) {
            throw new RequestRejectedException(400, "validation-failed", "The request body is not acceptable", errors);
        }

        verifier.verify(request);

        Optional<DeviceKeys> existing = deviceKeys.findById(deviceId);
        if (existing.isPresent() && !existing.get().getUserId().equals(userId)) {
            throw new RequestRejectedException(403, "forbidden", "deviceId is already owned by another user", null);
        }

        Instant now = Instant.now();
        DeviceKeys dk = new DeviceKeys();
        dk.setDeviceId(deviceId);
        dk.setUserId(userId);
        dk.setRegistrationId(request.getRegistrationId());
        dk.setIdentityKey(decode(request.getIdentityKey()));
        dk.setSignatureScheme(request.getSignatureScheme());
        dk.setCreatedAt(now);
        dk.setUpdatedAt(now);
        deviceKeys.save(dk);

        SignedPreKey spk = new SignedPreKey();
        spk.setDeviceId(deviceId);
        spk.setKeyId(request.getSignedPreKey().getKeyId());
        spk.setPublicKey(decode(request.getSignedPreKey().getPublicKey()));
        spk.setSignature(decode(request.getSignedPreKey().getSignature()));
        spk.setCreatedAt(now);
        signedPreKeys.save(spk); // upsert by (device_id, key_id)

        List<OneTimePreKeyView> preKeys = request.getOneTimePreKeys() == null ? List.of() : request.getOneTimePreKeys();
        for (OneTimePreKeyView otp : preKeys) {
            jdbc.update(
                "INSERT INTO one_time_prekeys (device_id, key_id, public_key) VALUES (?, ?, ?) "
                + "ON CONFLICT (device_id, key_id) DO NOTHING",
                deviceId, otp.getKeyId(), decode(otp.getPublicKey()));
        }

        Long unused = jdbc.queryForObject(
            "SELECT COUNT(*) FROM one_time_prekeys WHERE device_id = ? AND used_at IS NULL",
            Long.class, deviceId);
        if (unused != null && unused > 200) {
            throw new RequestRejectedException(400, "validation-failed",
                "too many unused one-time prekeys for device", null);
        }
    }

    @Transactional
    public io.phoenixseal.contracts.key.KeyBundleResponse fetch(UUID userId) {
        List<DeviceKeys> devices = deviceKeys.findByUserId(userId);
        io.phoenixseal.contracts.key.KeyBundleResponse response = new io.phoenixseal.contracts.key.KeyBundleResponse();
        response.setUserId(userId);
        List<io.phoenixseal.contracts.key.DeviceKeyBundle> bundles = new ArrayList<>(devices.size());
        for (DeviceKeys dk : devices) {
            bundles.add(buildBundle(dk));
        }
        response.setDevices(bundles);
        return response;
    }

    private io.phoenixseal.contracts.key.DeviceKeyBundle buildBundle(DeviceKeys dk) {
        io.phoenixseal.contracts.key.DeviceKeyBundle bundle = new io.phoenixseal.contracts.key.DeviceKeyBundle();
        bundle.setDeviceId(dk.getDeviceId());
        bundle.setRegistrationId(dk.getRegistrationId());
        bundle.setIdentityKey(encode(dk.getIdentityKey()));
        bundle.setSignatureScheme(dk.getSignatureScheme());

        SignedPreKey spk = signedPreKeys.findTopByDeviceIdOrderByKeyIdDesc(dk.getDeviceId());
        if (spk != null) {
            SignedPreKeyView view = new SignedPreKeyView();
            view.setKeyId(spk.getKeyId());
            view.setPublicKey(encode(spk.getPublicKey()));
            view.setSignature(encode(spk.getSignature()));
            bundle.setSignedPreKey(view);
        }
        bundle.setOneTimePreKey(consumeOneUnused(dk.getDeviceId()));
        return bundle;
    }

    private io.phoenixseal.contracts.key.OneTimePreKeyView consumeOneUnused(UUID deviceId) {
        try {
            Map<String, Object> row = jdbc.queryForMap(
                "SELECT key_id, public_key FROM one_time_prekeys "
                + "WHERE device_id = ? AND used_at IS NULL ORDER BY key_id LIMIT 1 FOR UPDATE SKIP LOCKED",
                deviceId);
            Integer keyId = (Integer) row.get("key_id");
            byte[] publicKey = (byte[]) row.get("public_key");
            jdbc.update(
                "UPDATE one_time_prekeys SET used_at = now() WHERE device_id = ? AND key_id = ? AND used_at IS NULL",
                deviceId, keyId);
            io.phoenixseal.contracts.key.OneTimePreKeyView view = new io.phoenixseal.contracts.key.OneTimePreKeyView();
            view.setKeyId(keyId);
            view.setPublicKey(encode(publicKey));
            return view;
        } catch (EmptyResultDataAccessException e) {
            return null;
        }
    }

    private List<ProblemField> validatePublish(KeyBundlePublishRequest r) {
        List<ProblemField> errors = new ArrayList<>();

        if (r.getRegistrationId() == null || r.getRegistrationId() < 1 || r.getRegistrationId() > 16383) {
            errors.add(field("/registrationId", "invalid-format", "must be between 1 and 16383"));
        }

        if (r.getIdentityKey() == null) {
            errors.add(field("/identityKey", "required", "required"));
        } else if (decodeLength(r.getIdentityKey()) != 32) {
            errors.add(field("/identityKey", "invalid-format", "must decode to 32 bytes"));
        }

        String scheme = r.getSignatureScheme();
        if (scheme == null) {
            errors.add(field("/signatureScheme", "required", "required"));
        } else if (!"xeddsa".equals(scheme)) {
            errors.add(field("/signatureScheme", "invalid-format", "only xeddsa is accepted"));
        }

        if (r.getSignedPreKey() == null) {
            errors.add(field("/signedPreKey", "required", "required"));
        } else {
            SignedPreKeyView spk = r.getSignedPreKey();
            String prefix = "/signedPreKey";
            if (spk.getKeyId() == null || spk.getKeyId() < 0) {
                errors.add(field(prefix + "/keyId", "invalid-format", "must be non-negative"));
            }
            if (spk.getPublicKey() == null) {
                errors.add(field(prefix + "/publicKey", "required", "required"));
            } else if (decodeLength(spk.getPublicKey()) != 32) {
                errors.add(field(prefix + "/publicKey", "invalid-format", "must decode to 32 bytes"));
            }
            if (spk.getSignature() == null) {
                errors.add(field(prefix + "/signature", "required", "required"));
            } else if (decodeLength(spk.getSignature()) != 64) {
                errors.add(field(prefix + "/signature", "invalid-format", "must decode to 64 bytes"));
            }
        }

        List<OneTimePreKeyView> preKeys = r.getOneTimePreKeys();
        if (preKeys != null) {
            if (preKeys.size() > 100) {
                errors.add(field("/oneTimePreKeys", "invalid-format", "at most 100 entries"));
            }
            for (int i = 0; i < preKeys.size(); i++) {
                OneTimePreKeyView otp = preKeys.get(i);
                String prefix = "/oneTimePreKeys/" + i;
                if (otp.getKeyId() == null || otp.getKeyId() < 0) {
                    errors.add(field(prefix + "/keyId", "invalid-format", "must be non-negative"));
                }
                if (otp.getPublicKey() == null) {
                    errors.add(field(prefix + "/publicKey", "required", "required"));
                } else if (decodeLength(otp.getPublicKey()) != 32) {
                    errors.add(field(prefix + "/publicKey", "invalid-format", "must decode to 32 bytes"));
                }
            }
        }

        return errors;
    }

    private static int decodeLength(String base64) {
        try {
            return Base64.getDecoder().decode(base64).length;
        } catch (IllegalArgumentException e) {
            return -1;
        }
    }

    private static byte[] decode(String base64) {
        return Base64.getDecoder().decode(base64);
    }

    private static String encode(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static ProblemField field(String pointer, String code, String detail) {
        ProblemField f = new ProblemField();
        f.setPointer(pointer);
        f.setCode(code);
        f.setDetail(detail);
        return f;
    }
}
