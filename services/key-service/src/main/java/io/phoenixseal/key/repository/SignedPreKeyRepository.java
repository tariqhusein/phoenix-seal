package io.phoenixseal.key.repository;

import io.phoenixseal.key.domain.SignedPreKey;
import io.phoenixseal.key.domain.SignedPreKeyId;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for signed-prekey rows. */
public interface SignedPreKeyRepository extends JpaRepository<SignedPreKey, SignedPreKeyId> {

  /** Returns the device's signed prekey with the highest {@code keyId}, or {@code null}. */
  SignedPreKey findTopByDeviceIdOrderByKeyIdDesc(UUID deviceId);
}
