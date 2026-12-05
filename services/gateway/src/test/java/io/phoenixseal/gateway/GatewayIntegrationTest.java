package io.phoenixseal.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;
import org.springframework.context.ApplicationContext;

/**
 * Focused, docker-free coverage for the gateway: application context loads, the
 * configured routes are present, and the liveness/readiness health probes return UP.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class GatewayIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private RouteDefinitionLocator routeDefinitionLocator;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void applicationContextLoads() {
        assertThat(context).isNotNull();
        assertThat(context.getBeanDefinitionCount()).isGreaterThan(0);
    }

    @Test
    void routesAreConfigured() {
        List<String> ids = routeDefinitionLocator.getRouteDefinitions()
            .map(RouteDefinition::getId)
            .collectList()
            .block(Duration.ofSeconds(5));
        assertThat(ids).isNotNull();
        assertThat(ids).contains("key-service", "message-service-messages", "message-service-conversations");
    }

    @Test
    void healthProbesAreUp() throws Exception {
        HttpResponse<String> liveness = http.send(request("/actuator/health/liveness"),
            HttpResponse.BodyHandlers.ofString());
        assertThat(liveness.statusCode()).isEqualTo(200);
        assertThat(liveness.body()).contains("\"status\":\"UP\"");

        HttpResponse<String> readiness = http.send(request("/actuator/health/readiness"),
            HttpResponse.BodyHandlers.ofString());
        assertThat(readiness.statusCode()).isEqualTo(200);
        assertThat(readiness.body()).contains("\"status\":\"UP\"");
    }

    private HttpRequest request(String path) {
        return HttpRequest.newBuilder().uri(URI.create("http://localhost:" + port + path)).GET().build();
    }
}
