package io.phoenixseal.contracts.problem;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Builder;
import lombok.Data;

/** One entry of a problem's {@code errors[]} array, present only for validation failures. */
@Data
@Builder
@JsonPropertyOrder({"pointer", "code", "detail"})
public class ProblemField {

  private String pointer;

  private String code;

  private String detail;
}
