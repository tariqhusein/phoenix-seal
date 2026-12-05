package io.phoenixseal.common.security;

/** Thrown when a shared-secret JWT is missing or invalid. Carries the HTTP status to use. */
public class SharedSecretJwtException extends Exception {

  private static final long serialVersionUID = 1L;

  private final int status;

  /** Creates the exception with the HTTP status and client-safe message to surface. */
  public SharedSecretJwtException(int status, String message) {
    super(message);
    this.status = status;
  }

  public int getStatus() {
    return status;
  }
}
