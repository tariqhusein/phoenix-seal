package io.phoenixseal.common.security;

import java.util.Optional;
import org.springframework.lang.Nullable;

/**
 * Request-scoped holder for the authenticated identity propagated by the gateway.
 * Populated from the trusted {@code X-User-Id} header set by the gateway after JWT validation.
 * Never trust caller-supplied user identifiers from request body or query parameters.
 */
public final class UserContext {

  private static final ThreadLocal<UserContext> HOLDER = new ThreadLocal<>();

  private final String userId;
  private final String correlationId;

  private UserContext(String userId, String correlationId) {
    this.userId = userId;
    this.correlationId = correlationId;
  }

  /**
   * Sets the current request's user context.
   *
   * @param userId the authenticated user identifier from the gateway
   * @param correlationId the correlation ID for request tracing
   */
  public static void set(String userId, String correlationId) {
    HOLDER.set(new UserContext(userId, correlationId));
  }

  /**
   * Clears the current request's user context.
   */
  public static void clear() {
    HOLDER.remove();
  }

  /**
   * Returns the current request's user context, if available.
   *
   * @return the user context, or {@link Optional#empty()} if not set
   */
  public static Optional<UserContext> get() {
    return Optional.ofNullable(HOLDER.get());
  }

  /**
   * Returns the authenticated user identifier, or {@code null} if not set.
   *
   * @return the user ID, or {@code null}
   */
  @Nullable
  public static String getUserId() {
    UserContext ctx = HOLDER.get();
    return ctx != null ? ctx.userId : null;
  }

  /**
   * Returns the correlation ID, or {@code null} if not set.
   *
   * @return the correlation ID, or {@code null}
   */
  @Nullable
  public static String getCorrelationId() {
    UserContext ctx = HOLDER.get();
    return ctx != null ? ctx.correlationId : null;
  }

  /**
   * Returns the authenticated user identifier.
   *
   * @return the user ID
   * @throws IllegalStateException if the context is not set
   */
  public String requireUserId() {
    if (userId == null) {
      throw new IllegalStateException("UserContext not set");
    }
    return userId;
  }

  /**
   * Returns the correlation ID.
   *
   * @return the correlation ID
   * @throws IllegalStateException if the context is not set
   */
  public String requireCorrelationId() {
    if (correlationId == null) {
      throw new IllegalStateException("UserContext not set");
    }
    return correlationId;
  }

  public String getUserIdValue() {
    return userId;
  }

  public String getCorrelationIdValue() {
    return correlationId;
  }
}