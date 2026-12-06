package io.phoenixseal.message.seed;

import java.util.UUID;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Seeds a dev conversation and its two members so a send can be exercised without a conversation
 * API.
 */
@Component
@ConditionalOnProperty(name = "phoenixseal.dev.seed", havingValue = "true")
public class DevSeedData implements CommandLineRunner {

  private static final UUID CONVERSATION = UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final UUID USER_11 = UUID.fromString("00000000-0000-4000-8000-000000000011");
  private static final UUID DEVICE_111 = UUID.fromString("00000000-0000-4000-8000-000000000111");
  private static final UUID DEVICE_112 = UUID.fromString("00000000-0000-4000-8000-000000000112");
  private static final UUID USER_21 = UUID.fromString("00000000-0000-4000-8000-000000000021");
  private static final UUID DEVICE_211 = UUID.fromString("00000000-0000-4000-8000-000000000211");

  private final JdbcTemplate jdbc;

  /** Wires the seed runner to the message database. */
  public DevSeedData(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void run(String... args) {
    jdbc.update(
        "INSERT INTO conversation_ref (conversation_id, created_at) VALUES (?, now()) "
            + "ON CONFLICT (conversation_id) DO NOTHING",
        CONVERSATION);
    jdbc.update(
        "INSERT INTO conversation_member_ref (conversation_id, user_id) VALUES (?, ?), (?, ?) "
            + "ON CONFLICT (conversation_id, user_id) DO NOTHING",
        CONVERSATION,
        USER_11,
        CONVERSATION,
        USER_21);
    jdbc.update(
        "INSERT INTO conversation_sequences (conversation_id, last_seq) VALUES (?, 0) "
            + "ON CONFLICT (conversation_id) DO NOTHING",
        CONVERSATION);
  }
}
