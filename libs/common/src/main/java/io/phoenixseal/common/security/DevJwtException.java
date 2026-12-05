package io.phoenixseal.common.security;

/** Thrown when a dev JWT is missing or invalid. Carries the HTTP status to use. */
public class DevJwtException extends Exception {

  private static final long serialVersionUID = 1L;

  private final int status;

  /** Creates the exception with the HTTP status and client-safe message to surface. */
  public DevJwtException(int status, String message) {
    super(message);
    this.status = status;
  }

  public int getStatus() {
    return status;
  }
}
