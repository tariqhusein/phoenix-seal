package io.phoenixseal.contracts.problem;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.List;
import lombok.Builder;
import lombok.Data;

/**
 * RFC 7807 problem+json body (ADR-0002 &#167;6). {@code errors} is present only for
 * validation-failed.
 */
@Data
@Builder
@JsonPropertyOrder({
  "type",
  "title",
  "status",
  "detail",
  "instance",
  "code",
  "correlationId",
  "errors"
})
@JsonInclude(JsonInclude.Include.NON_NULL)
public class Problem {

  private String type;

  private String title;

  private Integer status;

  private String detail;

  private String instance;

  private String code;

  private String correlationId;

  private List<ProblemField> errors;
}
