package io.phoenixseal.contracts.problem;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;

@Data
@JsonPropertyOrder({"pointer", "code", "detail"})
public class ProblemField {

    private String pointer;

    private String code;

    private String detail;
}
