package io.phoenixseal.conversation;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Conversation-service entry point (Phase 0 shell). */
@SpringBootApplication
public class ConversationServiceApplication {
  /** Starts the conversation service. */
  public static void main(String[] args) {
    SpringApplication.run(ConversationServiceApplication.class, args);
  }
}
