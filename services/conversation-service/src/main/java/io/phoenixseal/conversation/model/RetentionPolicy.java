package io.phoenixseal.conversation.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * Retention policy for a conversation.
 * Supports three types: DEFAULT (no auto-delete), TIME_BASED (TTL), MESSAGE_COUNT (max messages).
 */
@JsonTypeInfo(
    use = JsonTypeInfo.Id.NAME,
    include = JsonTypeInfo.As.EXISTING_PROPERTY,
    property = "type",
    visible = true
)
@JsonSubTypes({
    @JsonSubTypes.Type(value = RetentionPolicy.DefaultRetentionPolicy.class, name = "DEFAULT"),
    @JsonSubTypes.Type(value = RetentionPolicy.TimeBasedRetentionPolicy.class, name = "TIME_BASED"),
    @JsonSubTypes.Type(value = RetentionPolicy.MessageCountRetentionPolicy.class, name = "MESSAGE_COUNT")
})
@JsonIgnoreProperties(ignoreUnknown = true)
public abstract class RetentionPolicy {

    /** Discriminator mirrored into JSON as the "type" property. */
    @JsonProperty("type")
    protected Type type;

    /**
     * Retention policy types.
     */
    public enum Type {
        /**
         * No automatic deletion.
         */
        DEFAULT,
        /**
         * Time-based retention with TTL.
         */
        TIME_BASED,
        /**
         * Message count-based retention.
         */
        MESSAGE_COUNT
    }

    protected RetentionPolicy() {}

    protected RetentionPolicy(Type type) {
        this.type = type;
    }

    public Type getType() {
        return type;
    }

    public void setType(Type type) {
        this.type = type;
    }

    /**
     * Legacy alias for {@link #getType()}; hidden from Jackson to avoid duplicate output.
     *
     * @return the policy type
     */
    @JsonIgnore
    public Type getRetentionType() {
        return type;
    }

    /**
     * Legacy alias for {@link #setType(Type)}; hidden from Jackson.
     *
     * @param retentionType the policy type
     */
    @JsonIgnore
    public void setRetentionType(Type retentionType) {
        this.type = retentionType;
    }

    /**
     * Default policy - no automatic deletion.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DefaultRetentionPolicy extends RetentionPolicy {

        public DefaultRetentionPolicy() {
            super(Type.DEFAULT);
        }
    }

    /**
     * Time-based retention - messages auto-deleted after TTL days.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    @EqualsAndHashCode(callSuper = false)
    public static class TimeBasedRetentionPolicy extends RetentionPolicy {

        @Min(value = 1, message = "ttlDays must be at least 1")
        @Max(value = 365, message = "ttlDays must be at most 365")
        @JsonProperty("ttlDays")
        private int ttlDays;
    }

    /**
     * Message count-based retention - keeps only the latest N messages.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    @EqualsAndHashCode(callSuper = false)
    public static class MessageCountRetentionPolicy extends RetentionPolicy {

        @Min(value = 100, message = "maxMessages must be at least 100")
        @Max(value = 10000, message = "maxMessages must be at most 10000")
        @JsonProperty("maxMessages")
        private int maxMessages;
    }

    /**
     * Creates a default retention policy (no auto-delete).
     *
     * @return the default retention policy
     */
    public static RetentionPolicy defaultPolicy() {
        return new DefaultRetentionPolicy();
    }

    /**
     * Creates a time-based retention policy.
     *
     * @param ttlDays the TTL in days (1-365)
     * @return the time-based retention policy
     */
    public static RetentionPolicy timeBased(int ttlDays) {
        TimeBasedRetentionPolicy policy =
            TimeBasedRetentionPolicy.builder().ttlDays(ttlDays).build();
        policy.setType(Type.TIME_BASED);
        return policy;
    }

    /**
     * Creates a message count-based retention policy.
     *
     * @param maxMessages the maximum number of messages (100-10000)
     * @return the message count-based retention policy
     */
    public static RetentionPolicy messageCount(int maxMessages) {
        MessageCountRetentionPolicy policy =
            MessageCountRetentionPolicy.builder().maxMessages(maxMessages).build();
        policy.setType(Type.MESSAGE_COUNT);
        return policy;
    }
}
