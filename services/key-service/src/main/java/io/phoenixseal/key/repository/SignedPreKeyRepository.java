package io.phoenixseal.key.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import io.phoenixseal.key.domain.SignedPreKey;
import io.phoenixseal.key.domain.SignedPreKeyId;

public interface SignedPreKeyRepository extends JpaRepository<SignedPreKey, SignedPreKeyId> {

    SignedPreKey findTopByDeviceIdOrderByKeyIdDesc(UUID deviceId);
}
