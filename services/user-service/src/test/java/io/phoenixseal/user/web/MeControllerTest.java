package io.phoenixseal.user.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.common.security.UserContext;
import io.phoenixseal.user.UserServiceApplication;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.r2dbc.connection.init.ConnectionFactoryInitializer;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * Tests for MeController. Uses @SpringBootTest with an in-memory H2 database and the schema
 * initializer stubbed out so the PostgreSQL migration is not applied.
 */
@SpringBootTest(classes = UserServiceApplication.class)
@TestPropertySource(
    properties = {
      "spring.r2dbc.url=r2dbc:h2:mem:///testdb;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
      "spring.r2dbc.username=sa",
      "spring.r2dbc.password=",
      "spring.sql.init.mode=never",
      "spring.flyway.enabled=false"
    })
class MeControllerTest {

  @MockitoBean private ConnectionFactoryInitializer connectionFactoryInitializer;

  @Autowired private WebApplicationContext webApplicationContext;

  private ObjectMapper objectMapper = new ObjectMapper();

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).build();
  }

  @AfterEach
  void tearDown() {
    UserContext.clear();
  }

  @Test
  void me_withUserContext_returnsUserId() throws Exception {
    UserContext.set("user-123", "corr-456");

    MvcResult result = mockMvc.perform(get("/api/v1/me")).andExpect(status().isOk()).andReturn();

    String content = result.getResponse().getContentAsString();
    assertThat(content).contains("user-123");

    MeResponse response = objectMapper.readValue(content, MeResponse.class);
    assertThat(response.userId()).isEqualTo("user-123");
  }

  @Test
  void me_withServiceUserContext_returnsServicePrincipal() throws Exception {
    UserContext.set("service:message-service", "corr-789");

    MvcResult result = mockMvc.perform(get("/api/v1/me")).andExpect(status().isOk()).andReturn();

    String content = result.getResponse().getContentAsString();
    MeResponse response = objectMapper.readValue(content, MeResponse.class);
    assertThat(response.userId()).isEqualTo("service:message-service");
  }

  @Test
  void me_withoutUserContext_returns401() throws Exception {
    // No UserContext set

    mockMvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
  }

  @Test
  void profile_withoutPersistedUser_returnsEmptyProfile() throws Exception {
    UserContext.set("user-123", "corr-456");

    mockMvc.perform(get("/api/v1/me/profile"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.displayName").doesNotExist());
  }

  /** Response record for deserialization. */
  record MeResponse(String userId) {}
}
