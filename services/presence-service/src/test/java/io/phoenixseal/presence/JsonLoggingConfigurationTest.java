package io.phoenixseal.presence;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.OutputStreamAppender;
import ch.qos.logback.core.encoder.Encoder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.loki4j.logback.Loki4jAppender;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import net.logstash.logback.encoder.LoggingEventCompositeJsonEncoder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.slf4j.LoggerFactory;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.mock.env.MockEnvironment;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Verifies the JSON logging configuration shipped in {@code logback-spring.xml} by loading the
 * real file through Spring Boot's logging system, once for the default profile. The console
 * encoder must emit exactly one JSON object per line with {@code timestamp}, {@code level},
 * {@code logger}, {@code message}, {@code traceId}, {@code spanId} and {@code correlationId},
 * keep stack traces as a JSON field, and the Loki appender must only exist under the {@code docker}
 * profile so non-docker runs never open network connections. The docker-profile gating is verified
 * statically by parsing {@code logback-spring.xml}.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class JsonLoggingConfigurationTest {

  private static final LoggingSystem LOGGING_SYSTEM =
      LoggingSystem.get(JsonLoggingConfigurationTest.class.getClassLoader());

  private final LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();

  @AfterAll
  static void restoreDefaultLoggingConfiguration() {
    initializeLogging(defaultEnvironment());
  }

  @Test
  @Order(1)
  void consoleEncoderEmitsOneJsonObjectPerLineWithCorrelationKeys() throws Exception {
    initializeLogging(defaultEnvironment());

    byte[] encoded =
        jsonConsoleEncoder().encode(event(Level.INFO, "hello structured world", null));
    String line = new String(encoded, StandardCharsets.UTF_8).strip();

    assertThat(line).doesNotContain("\n");
    JsonNode node = new ObjectMapper().readTree(line);
    assertThat(node.get("timestamp").asText()).isNotBlank();
    assertThat(node.get("level").asText()).isEqualTo("INFO");
    assertThat(node.get("logger").asText())
        .contains(JsonLoggingConfigurationTest.class.getSimpleName());
    assertThat(node.get("message").asText()).isEqualTo("hello structured world");
    assertThat(node.has("traceId")).isTrue();
    assertThat(node.has("spanId")).isTrue();
    assertThat(node.has("correlationId")).isTrue();
    assertThat(node.has("stackTrace")).isFalse();
  }

  @Test
  @Order(2)
  void consoleEncoderKeepsStackTraceAsJsonFieldWhenEventHasThrowable() throws Exception {
    initializeLogging(defaultEnvironment());

    Encoder<ILoggingEvent> encoder = jsonConsoleEncoder();
    byte[] encoded =
        encoder.encode(event(Level.ERROR, "boom", new IllegalStateException("kaboom")));
    JsonNode node =
        new ObjectMapper().readTree(new String(encoded, StandardCharsets.UTF_8).strip());

    assertThat(node.get("level").asText()).isEqualTo("ERROR");
    assertThat(node.get("stackTrace").asText())
        .contains("IllegalStateException")
        .contains("kaboom");
  }

  @Test
  @Order(3)
  void lokiAppenderIsAbsentOutsideDockerProfile() {
    initializeLogging(defaultEnvironment());

    for (Appender<ILoggingEvent> appender : rootAppenders()) {
      assertThat(appender).isNotInstanceOf(Loki4jAppender.class);
    }
  }

  @Test
  @Order(4)
  void logbackSpringXmlGatesLokiAppenderWithDockerProfile() throws Exception {
    // Parse the actual logback-spring.xml from the classpath
    try (InputStream is = getClass().getClassLoader().getResourceAsStream("logback-spring.xml")) {
      assertThat(is).as("logback-spring.xml must be present on classpath").isNotNull();

      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setNamespaceAware(false);
      Document doc = factory.newDocumentBuilder().parse(is);

      // Verify: Loki appender is defined inside <springProfile name="docker">
      NodeList lokiAppenders = doc.getElementsByTagName("appender");
      boolean lokiAppenderFoundInDockerProfile = false;
      for (int i = 0; i < lokiAppenders.getLength(); i++) {
        Element appender = (Element) lokiAppenders.item(i);
        if ("LOKI".equals(appender.getAttribute("name"))
            && "com.github.loki4j.logback.Loki4jAppender".equals(appender.getAttribute("class"))) {
          // Check if parent is springProfile with name="docker"
          Element parent = (Element) appender.getParentNode();
          if ("springProfile".equals(parent.getTagName())
              && "docker".equals(parent.getAttribute("name"))) {
            lokiAppenderFoundInDockerProfile = true;
            break;
          }
        }
      }
      assertThat(lokiAppenderFoundInDockerProfile)
          .as("LOKI appender must be defined inside <springProfile name=\"docker\">")
          .isTrue();

      // Verify: root logger references LOKI only inside <springProfile name="docker">
      NodeList springProfiles = doc.getElementsByTagName("springProfile");
      boolean dockerRootHasLokiRef = false;
      boolean nonDockerRootHasLokiRef = false;
      for (int i = 0; i < springProfiles.getLength(); i++) {
        Element profile = (Element) springProfiles.item(i);
        String profileName = profile.getAttribute("name");
        NodeList roots = profile.getElementsByTagName("root");
        for (int r = 0; r < roots.getLength(); r++) {
          Element root = (Element) roots.item(r);
          NodeList refs = root.getElementsByTagName("appender-ref");
          boolean hasLokiRef = false;
          for (int j = 0; j < refs.getLength(); j++) {
            Element ref = (Element) refs.item(j);
            if ("LOKI".equals(ref.getAttribute("ref"))) {
              hasLokiRef = true;
              break;
            }
          }
          if (hasLokiRef) {
            if ("docker".equals(profileName)) {
              dockerRootHasLokiRef = true;
            } else {
              nonDockerRootHasLokiRef = true;
            }
          }
        }
      }
      assertThat(dockerRootHasLokiRef)
          .as("Root logger inside <springProfile name=\"docker\"> must reference LOKI appender")
          .isTrue();
      assertThat(nonDockerRootHasLokiRef)
          .as("Root logger outside docker profile must NOT reference LOKI appender")
          .isFalse();
    }
  }

  private static void initializeLogging(MockEnvironment environment) {
    LOGGING_SYSTEM.beforeInitialize();
    LOGGING_SYSTEM.initialize(new LoggingInitializationContext(environment), null, null);
  }

  private static MockEnvironment defaultEnvironment() {
    MockEnvironment environment = new MockEnvironment();
    environment.setProperty("spring.application.name", "presence-service");
    return environment;
  }

  private Encoder<ILoggingEvent> jsonConsoleEncoder() {
    for (Appender<ILoggingEvent> appender : rootAppenders()) {
      if (appender instanceof OutputStreamAppender<ILoggingEvent> streamAppender
          && streamAppender.getEncoder()
              instanceof LoggingEventCompositeJsonEncoder jsonEncoder) {
        return jsonEncoder;
      }
    }
    throw new AssertionError(
        "No console appender with LoggingEventCompositeJsonEncoder is attached to the root logger");
  }

  private Iterable<Appender<ILoggingEvent>> rootAppenders() {
    return () -> rootLogger().iteratorForAppenders();
  }

  private Logger rootLogger() {
    return context.getLogger(Logger.ROOT_LOGGER_NAME);
  }

  private ILoggingEvent event(Level level, String message, Throwable throwable) {
    Logger logger = context.getLogger(JsonLoggingConfigurationTest.class);
    return new LoggingEvent(
        JsonLoggingConfigurationTest.class.getName(), logger, level, message, throwable, null);
  }
}
