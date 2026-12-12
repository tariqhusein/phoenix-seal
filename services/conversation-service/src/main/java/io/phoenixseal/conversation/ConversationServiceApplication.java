package io.phoenixseal.conversation;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;

/**
 * Conversation-service entry point.
 */
@SpringBootApplication
@EnableFeignClients(basePackages = "io.phoenixseal.conversation.client")
public class ConversationServiceApplication {

  /** Starts the conversation service. */
  public static void main(String[] args) {
    SpringApplication.run(ConversationServiceApplication.class, args);
  }
}