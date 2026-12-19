package io.phoenixseal.gateway.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.HandlerMapping;
import org.springframework.web.reactive.handler.SimpleUrlHandlerMapping;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.server.RequestUpgradeStrategy;
import org.springframework.web.reactive.socket.server.WebSocketService;
import org.springframework.web.reactive.socket.server.support.HandshakeWebSocketService;
import org.springframework.web.reactive.socket.server.support.WebSocketHandlerAdapter;
import org.springframework.web.reactive.socket.server.upgrade.ReactorNettyRequestUpgradeStrategy;
import org.springframework.web.server.ServerWebExchange;

/** WebSocket configuration for the /ws endpoint using reactive WebFlux. */
@Configuration
public class WebSocketConfig {

  private final ReactiveWebSocketHandler webSocketHandler;

  /**
   * Creates WebSocket endpoint configuration.
   *
   * @param webSocketHandler realtime WebSocket handler
   */
  public WebSocketConfig(ReactiveWebSocketHandler webSocketHandler) {
    this.webSocketHandler = webSocketHandler;
  }

  /** Creates the JSON mapper used by the realtime handshake. */
  @Bean
  public ObjectMapper objectMapper() {
    return new ObjectMapper();
  }

  /** Maps the realtime endpoint. */
  @Bean
  public HandlerMapping handlerMapping() {
    SimpleUrlHandlerMapping mapping = new SimpleUrlHandlerMapping();
    mapping.setUrlMap(Map.of("/ws", webSocketHandler));
    mapping.setOrder(10);
    return mapping;
  }

  /** Creates the WebSocket handler adapter. */
  @Bean
  @org.springframework.context.annotation.DependsOn("phoenixWebSocketService")
  public WebSocketHandlerAdapter handlerAdapter() {
    return new WebSocketHandlerAdapter(webSocketService());
  }

  /** Creates the WebSocket service. */
  @Bean(name = "phoenixWebSocketService")
  public WebSocketService webSocketService() {
    return new HandshakeWebSocketService(webSocketUpgradeStrategy());
  }

  /** Creates the upgrade strategy. */
  @Bean
  @org.springframework.context.annotation.Primary
  public RequestUpgradeStrategy webSocketUpgradeStrategy() {
    return new AuthenticatingUpgradeStrategy();
  }

  /**
   * Upgrade strategy. Authentication and rate limiting are performed by {@link
   * WebSocketHandshakeFilter} before this method can be called.
   */
  public static class AuthenticatingUpgradeStrategy extends ReactorNettyRequestUpgradeStrategy {

    @Override
    public reactor.core.publisher.Mono<Void> upgrade(
        ServerWebExchange exchange,
        WebSocketHandler handler,
        String subProtocol,
        java.util.function.Supplier<org.springframework.web.reactive.socket.HandshakeInfo>
            handshakeInfoFactory) {
      return super.upgrade(exchange, handler, subProtocol, handshakeInfoFactory);
    }
  }
}
