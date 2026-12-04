package io.phoenixseal.message.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import io.phoenixseal.message.domain.Message;

public interface MessageRepository extends JpaRepository<Message, UUID> {

    Optional<Message> findBySenderDeviceIdAndClientMessageId(UUID senderDeviceId, String clientMessageId);
}
