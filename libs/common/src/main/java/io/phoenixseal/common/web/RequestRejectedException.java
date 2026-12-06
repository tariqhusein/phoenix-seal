package io.phoenixseal.common.web;

import io.phoenixseal.contracts.problem.ProblemField;
import java.util.List;

/**
 * Carries a single RFC 7807 problem outcome: HTTP status, stable {@code code}, human {@code detail}
 * (authored constant, no secrets), and optional {@code errors[]}.
 */
public class RequestRejectedException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final int status;
  private final String code;
  private final String detail;
  private final List<ProblemField> errors;

  /** Creates the exception from a fully formed problem outcome. */
  public RequestRejectedException(
      int status, String code, String detail, List<ProblemField> errors) {
    super(detail);
    this.status = status;
    this.code = code;
    this.detail = detail;
    this.errors = errors;
  }

  public int getStatus() {
    return status;
  }

  public String getCode() {
    return code;
  }

  public String getDetail() {
    return detail;
  }

  public List<ProblemField> getErrors() {
    return errors;
  }
}
