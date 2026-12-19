package io.phoenixseal.user.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import io.phoenixseal.common.security.UserContext;
import io.phoenixseal.user.model.User;
import io.phoenixseal.user.repository.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

class MeControllerUnitTest {
  private static final UUID USER_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

  @AfterEach
  void clearContext() {
    UserContext.clear();
  }

  @Test
  void updateProfilePersistsProvidedFields() {
    UserRepository repository = org.mockito.Mockito.mock(UserRepository.class);
    User user = new User(USER_ID, "alice", null);
    when(repository.findById(USER_ID)).thenReturn(Mono.just(user));
    when(repository.save(any(User.class)))
        .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
    UserContext.set(USER_ID.toString(), "correlation");

    var response =
        new MeController(repository)
            .updateProfile(new MeController.ProfileUpdate("Alice", "Hello", "avatar"))
            .block();

    assertThat(response.getStatusCode().value()).isEqualTo(200);
    assertThat(response.getBody().displayName()).isEqualTo("Alice");
    assertThat(response.getBody().about()).isEqualTo("Hello");
    assertThat(response.getBody().avatarUrl()).isEqualTo("avatar");
  }

  @Test
  void updateProfileWithoutContextReturnsUnauthorized() {
    UserRepository repository = org.mockito.Mockito.mock(UserRepository.class);

    var response =
        new MeController(repository)
            .updateProfile(new MeController.ProfileUpdate("Alice", null, null))
            .block();

    assertThat(response.getStatusCode().value()).isEqualTo(401);
  }
}
