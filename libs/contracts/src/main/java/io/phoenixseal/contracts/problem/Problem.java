package io.phoenixseal.contracts.problem;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * RFC 7807 problem+json body (ADR-0002 &#167;6). {@code errors} is present only for validation-failed.
 */
@JsonPropertyOrder({"type", "title", "status", "detail", "instance", "code", "correlationId", "errors"})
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

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public Integer getStatus() {
        return status;
    }

    public void setStatus(Integer status) {
        this.status = status;
    }

    public String getDetail() {
        return detail;
    }

    public void setDetail(String detail) {
        this.detail = detail;
    }

    public String getInstance() {
        return instance;
    }

    public void setInstance(String instance) {
        this.instance = instance;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public void setCorrelationId(String correlationId) {
        this.correlationId = correlationId;
    }

    public List<ProblemField> getErrors() {
        return errors;
    }

    public void setErrors(List<ProblemField> errors) {
        this.errors = errors;
    }
}
