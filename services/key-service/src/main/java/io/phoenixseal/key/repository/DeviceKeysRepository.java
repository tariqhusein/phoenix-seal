package io.phoenixseal.key.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import io.phoenixseal.key.domain.DeviceKeys;

public interface DeviceKeysRepository extends JpaRepository<DeviceKeys, UUID> {

    List<DeviceKeys> findByUserId(UUID userId);

    Optional<DeviceKeys> findById(UUID deviceId);
}
