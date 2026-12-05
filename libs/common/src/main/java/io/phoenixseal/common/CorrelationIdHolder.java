package io.phoenixseal.common;

import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;

/**
 * Holds the {@code X-Correlation-ID} value in SLF4J MDC key {@code correlationId} for the duration
 * of one request (ADR-0002 &#167;7).
 */
public final class CorrelationIdHolder {

  static final String MDC_KEY = "correlationId";

  private static final Pattern FORMAT = Pattern.compile("^[A-Za-z0-9._-]{16,64}$");

  private CorrelationIdHolder() {}

  /** Binds {@code correlationId} to the request's MDC. */
  public static void set(String correlationId) {
    MDC.put(MDC_KEY, correlationId);
  }

  /** Returns the correlation id bound to this thread, or {@code null} outside a request. */
  public static String get() {
    return MDC.get(MDC_KEY);
  }

  /** Removes the correlation id from the thread's MDC. */
  public static void clear() {
    MDC.remove(MDC_KEY);
  }

  /** Returns a fresh v4 UUID to use as a correlation id. */
  public static String generate() {
    return UUID.randomUUID().toString();
  }

  /** Returns whether {@code correlationId} is an acceptable client-supplied value. */
  public static boolean isValid(String correlationId) {
    return correlationId != null && FORMAT.matcher(correlationId).matches();
  }
}
