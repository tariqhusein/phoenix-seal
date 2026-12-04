package io.phoenixseal.contracts.problem;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonPropertyOrder({"pointer", "code", "detail"})
public class ProblemField {

    private String pointer;

    private String code;

    private String detail;

    public String getPointer() {
        return pointer;
    }

    public void setPointer(String pointer) {
        this.pointer = pointer;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getDetail() {
        return detail;
    }

    public void setDetail(String detail) {
        this.detail = detail;
    }
}
