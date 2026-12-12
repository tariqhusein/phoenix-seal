package io.phoenixseal.conversation.repository;

import io.phoenixseal.conversation.entity.ConversationConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.Optional;

/**
 * Repository for conversation configuration.
 */
@Repository
public interface ConversationConfigRepository extends JpaRepository<ConversationConfig, String> {

  Optional<ConversationConfig> findByKey(String key);
}