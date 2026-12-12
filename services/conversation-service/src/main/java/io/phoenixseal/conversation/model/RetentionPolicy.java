package io.phoenixseal.conversation.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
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
    @JsonSubTypes.Type(value = RetentionPolicy.DefaultRetentionPolicy.class,
            name = "DEFAULT"),
    @JsonSubTypes.Type(value = RetentionPolicy.TimeBasedRetentionPolicy.class,
            name = "TIME_BASED"),
    @JsonSubTypes.Type(value = RetentionPolicy.MessageCountRetentionPolicy.class,
            name = "MESSAGE_COUNT")
})
@JsonIgnoreProperties(ignoreUnknown = true)
public abstract class RetentionPolicy {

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
     * Default policy - no automatic deletion.
     */
    @Data
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    @EqualsAndHashCode(callSuper = false)
    public static class DefaultRetentionPolicy extends RetentionPolicy {
        @NotNull
        @Builder.Default
        private Type type = Type.DEFAULT;
    }

    /**
     * Time-based retention - messages auto-deleted after TTL days.
     */
    @Data
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    @EqualsAndHashCode(callSuper = false)
    public static class TimeBasedRetentionPolicy extends RetentionPolicy {
        @NotNull
        @Builder.Default
        private Type type = Type.TIME_BASED;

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
    @JsonIgnoreProperties(ignoreUnknown = true)
    @EqualsAndHashCode(callSuper = false)
    public static class MessageCountRetentionPolicy extends RetentionPolicy {
        @NotNull
        @Builder.Default
        private Type type = Type.MESSAGE_COUNT;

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
        return DefaultRetentionPolicy.builder().build();
    }

    /**
     * Creates a time-based retention policy.
     *
     * @param ttlDays the TTL in days (1-365)
     * @return the time-based retention policy
     */
    public static RetentionPolicy timeBased(int ttlDays) {
        return TimeBasedRetentionPolicy.builder()
                .ttlDays(ttlDays)
                .build();
    }

    /**
     * Creates a message count-based retention policy.
     *
     * @param maxMessages the maximum number of messages (100-10000)
     * @return the message count-based retention policy
     */
    public static RetentionPolicy messageCount(int maxMessages) {
        return MessageCountRetentionPolicy.builder()
                .maxMessages(maxMessages)
                .build();
    }
}