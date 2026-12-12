package io.phoenixseal.conversation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Configuration entity for conversation service settings.
 */
@Entity
@Table(name = "conversation_config")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConversationConfig {

  @Id
  @Column(name = "key", nullable = false, length = 50)
  private String key;

  @Column(name = "value", nullable = false, length = 500)
  private String value;
}