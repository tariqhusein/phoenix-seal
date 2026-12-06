package io.phoenixseal.key.repository;

import io.phoenixseal.key.domain.DeviceKeys;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for device identity-key rows. */
public interface DeviceKeysRepository extends JpaRepository<DeviceKeys, UUID> {

  /** Returns every device of the given user. */
  List<DeviceKeys> findByUserId(UUID userId);

  /** Returns the keys of one device. */
  Optional<DeviceKeys> findById(UUID deviceId);
}
