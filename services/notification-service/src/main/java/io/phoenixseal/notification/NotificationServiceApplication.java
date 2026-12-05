package io.phoenixseal.notification;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Notification-service entry point (Phase 0 shell). */
@SpringBootApplication
public class NotificationServiceApplication {
  /** Starts the notification service. */
  public static void main(String[] args) {
    SpringApplication.run(NotificationServiceApplication.class, args);
  }
}
