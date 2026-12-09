package io.phoenixseal.user.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.phoenixseal.common.security.UserContext;
import io.phoenixseal.user.UserServiceApplication;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Tests for MeController.
 */
@SpringBootTest(classes = UserServiceApplication.class)
class MeControllerTest {

  @Autowired
  private WebApplicationContext webApplicationContext;

  @Autowired
  private ObjectMapper objectMapper;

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

    MvcResult result = mockMvc.perform(get("/api/v1/me"))
        .andExpect(status().isOk())
        .andReturn();

    String content = result.getResponse().getContentAsString();
    assertThat(content).contains("user-123");

    MeResponse response = objectMapper.readValue(content, MeResponse.class);
    assertThat(response.userId()).isEqualTo("user-123");
  }

  @Test
  void me_withServiceUserContext_returnsServicePrincipal() throws Exception {
    UserContext.set("service:message-service", "corr-789");

    MvcResult result = mockMvc.perform(get("/api/v1/me"))
        .andExpect(status().isOk())
        .andReturn();

    String content = result.getResponse().getContentAsString();
    MeResponse response = objectMapper.readValue(content, MeResponse.class);
    assertThat(response.userId()).isEqualTo("service:message-service");
  }

  @Test
  void me_withoutUserContext_returns401() throws Exception {
    // No UserContext set

    mockMvc.perform(get("/api/v1/me"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void profile_returns404() throws Exception {
    UserContext.set("user-123", "corr-456");

    mockMvc.perform(get("/api/v1/me/profile"))
        .andExpect(status().isNotFound());
  }

  /**
   * Response record for deserialization.
   */
  record MeResponse(String userId) {}
}