package io.phoenixseal.user.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ContactModelTest {

  @Test
  void contactConstructorPopulatesFields() {
    UUID userId = UUID.randomUUID();
    UUID contactUserId = UUID.randomUUID();
    Contact contact = new Contact(userId, contactUserId, "ACCEPTED");

    assertThat(contact.getUserId()).isEqualTo(userId);
    assertThat(contact.getContactUserId()).isEqualTo(contactUserId);
    assertThat(contact.getStatus()).isEqualTo("ACCEPTED");
    assertThat(contact.getCreatedAt()).isNotNull();
    assertThat(contact.getUpdatedAt()).isNotNull();
  }

  @Test
  void contactSettersReplaceValues() {
    Contact contact = new Contact();
    UUID userId = UUID.randomUUID();
    UUID contactUserId = UUID.randomUUID();
    Instant timestamp = Instant.now();

    contact.setId(9L);
    contact.setUserId(userId);
    contact.setContactUserId(contactUserId);
    contact.setStatus("BLOCKED");
    contact.setCreatedAt(timestamp);
    contact.setUpdatedAt(timestamp);

    assertThat(contact.getId()).isEqualTo(9L);
    assertThat(contact.getUserId()).isEqualTo(userId);
    assertThat(contact.getContactUserId()).isEqualTo(contactUserId);
    assertThat(contact.getStatus()).isEqualTo("BLOCKED");
    assertThat(contact.getCreatedAt()).isEqualTo(timestamp);
    assertThat(contact.getUpdatedAt()).isEqualTo(timestamp);
  }
}
