package io.phoenixseal.message;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.phoenixseal.contracts.key.KeyBundlePublishRequest;
import io.phoenixseal.contracts.key.SignedPreKeyView;
import io.phoenixseal.contracts.message.Envelope;
import io.phoenixseal.contracts.message.SendMessageRequest;

/**
 * End-to-end smoke test for the two-device journey (publish → send → replay → history →
 * long-poll) against the compose stack at {@code http://localhost:8080} (gateway).
 *
 * <p>Run with {@code -Dgroups=e2e -DbaseUrl=http://localhost:8080}. Excluded from the
 * default Surefire run via {@code surefire.excludedGroups=e2e}. Cannot run locally
 * without the compose stack (no Docker socket reachable by Testcontainers), but it must
 * compile.
 */
@Tag("e2e")
class E2eSmokeTest {

    private static final String BASE_URL = System.getProperty("baseUrl", "http://localhost:8080");
    private static final String SECRET = "test-secret";

    private static final UUID CONVERSATION = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID USER_11 = UUID.fromString("00000000-0000-4000-8000-000000000011");
    private static final UUID DEVICE_111 = UUID.fromString("00000000-0000-4000-8000-000000000111");
    private static final UUID USER_21 = UUID.fromString("00000000-0000-4000-8000-000000000021");
    private static final UUID DEVICE_211 = UUID.fromString("00000000-0000-4000-8000-000000000211");

    // Known-answer XEdDSA vector; the same bundle may be published for both devices.
    private static final String IDENTITY_KEY = "lSfuaoAUbm0v1SqOTYpDAyHtWafETHmCR//1lvgoyjQ=";
    private static final String SIGNED_PUBLIC_KEY = "WHRpPgIjsSz4GnIcs7jKwVUuALbUfnL0X3dZLyW05BI=";
    private static final String SIGNATURE = "PTgo2od/K8uXFTdCtYAMugeFBSUMyLdvIU5BnlX1nCi9k9ilPGhj/2cVIWqKJyAZaLX70a"
        + "BDD3Ogr1tTGX9XAA==";

    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void twoDeviceJourneyPublishSendReplayHistoryLongPoll() throws Exception {
        // 1. Publish key bundles for both devices (each device's owner signs).
        assertThat(publish(USER_11, DEVICE_111, jwt(USER_11, DEVICE_111))).isEqualTo(204);
        assertThat(publish(USER_21, DEVICE_211, jwt(USER_21, DEVICE_211))).isEqualTo(204);

        // 2. Send 1 envelope from DEVICE_111 to DEVICE_211 -> 201.
        SendMessageRequest request = sendRequest("e2e-msg-1", DEVICE_211);
        String body = mapper.writeValueAsString(request);
        HttpResponse<String> send = post("/api/v1/messages", body, jwt(USER_11, DEVICE_111), null);
        assertThat(send.statusCode()).isEqualTo(201);
        JsonNode sendBody = mapper.readTree(send.body());
        String messageId = sendBody.get("messageId").asText();
        long seq = sendBody.get("seq").asLong();
        String clientMessageId = sendBody.get("clientMessageId").asText();

        // 3. Replay identical body under same key -> 200, same messageId/seq.
        HttpResponse<String> replay = post("/api/v1/messages", body, jwt(USER_11, DEVICE_111), clientMessageId);
        assertThat(replay.statusCode()).isEqualTo(200);
        JsonNode replayBody = mapper.readTree(replay.body());
        assertThat(replayBody.get("messageId").asText()).isEqualTo(messageId);
        assertThat(replayBody.get("seq").asLong()).isEqualTo(seq);

        // 4. Different body under same key -> 409 idempotency-conflict.
        SendMessageRequest different = sendRequest("e2e-msg-1", DEVICE_211);
        different.getEnvelopes().get(0).setCiphertext(
            Base64.getEncoder().encodeToString("different-ciphertext".getBytes(StandardCharsets.UTF_8)));
        HttpResponse<String> conflict = post("/api/v1/messages", mapper.writeValueAsString(different),
            jwt(USER_11, DEVICE_111), clientMessageId);
        assertThat(conflict.statusCode()).isEqualTo(409);

        // 5. History -> ascending page with caller-device envelope for DEVICE_211.
        HttpResponse<String> history = get("/api/v1/conversations/" + CONVERSATION + "/messages",
            jwt(USER_21, DEVICE_211));
        assertThat(history.statusCode()).isEqualTo(200);
        JsonNode historyBody = mapper.readTree(history.body());
        assertThat(historyBody.get("messages").isArray()).isTrue();
        assertThat(historyBody.get("messages").size()).isEqualTo(1);
        JsonNode view = historyBody.get("messages").get(0);
        assertThat(view.get("seq").asLong()).isEqualTo(seq);
        JsonNode envelope = view.get("envelope");
        assertThat(envelope).isNotNull();
        assertThat(envelope.get("recipientDeviceId").asText()).isEqualTo(DEVICE_211.toString());

        // 6. Long-poll at head with wait=5 -> 200 empty page, nextAfterSeq echoes head.
        HttpResponse<String> poll = get(
            "/api/v1/conversations/" + CONVERSATION + "/messages?afterSeq=" + seq + "&wait=5",
            jwt(USER_21, DEVICE_211));
        assertThat(poll.statusCode()).isEqualTo(200);
        JsonNode pollBody = mapper.readTree(poll.body());
        assertThat(pollBody.get("messages").size()).isZero();
        assertThat(pollBody.get("nextAfterSeq").asLong()).isEqualTo(seq);

        // 7. Exactly one message.created.v1 on the Redpanda topic for this messageId.
        long createdCount = countTopicEvents("message.created.v1", messageId);
        assertThat(createdCount).isEqualTo(1);
    }

    /* ----------------------------- helpers ----------------------------- */

    private int publish(UUID userId, UUID deviceId, String token) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(BASE_URL + "/api/v1/users/%s/devices/%s/keys".formatted(userId, deviceId)))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + token)
            .PUT(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(validBundle())))
            .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        return response.statusCode();
    }

    private HttpResponse<String> post(String path, String body, String token, String idempotencyKey)
            throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
            .uri(URI.create(BASE_URL + path))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + token)
            .POST(HttpRequest.BodyPublishers.ofString(body));
        if (idempotencyKey != null) {
            builder.header("Idempotency-Key", idempotencyKey);
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(BASE_URL + path))
            .header("Authorization", "Bearer " + token)
            .GET()
            .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String jwt(UUID sub, UUID dev) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String header = b64url("{\"alg\":\"HS256\",\"typ\":\"JWT\"}");
        long exp = Instant.now().getEpochSecond() + 3600;
        String payload = b64url(("{\"sub\":\"" + sub + "\",\"dev\":\"" + dev
            + "\",\"iss\":\"phoenixseal-dev\",\"exp\":" + exp + "}").getBytes(StandardCharsets.UTF_8));
        byte[] sig = mac.doFinal((header + "." + payload).getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + "." + b64url(sig);
    }

    private static String b64url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String b64url(String s) {
        return b64url(s.getBytes(StandardCharsets.UTF_8));
    }

    private SendMessageRequest sendRequest(String clientMessageId, UUID recipientDeviceId) {
        SendMessageRequest send = new SendMessageRequest();
        send.setConversationId(CONVERSATION);
        send.setClientMessageId(clientMessageId);
        Envelope envelope = new Envelope();
        envelope.setRecipientDeviceId(recipientDeviceId);
        envelope.setCiphertext(Base64.getEncoder().encodeToString("ciphertext-bytes".getBytes(StandardCharsets.UTF_8)));
        envelope.setKeyMetadata(mapper.createObjectNode().put("scheme", "signal-v1"));
        send.setEnvelopes(List.of(envelope));
        return send;
    }

    private KeyBundlePublishRequest validBundle() {
        KeyBundlePublishRequest request = new KeyBundlePublishRequest();
        request.setRegistrationId(1234);
        request.setIdentityKey(IDENTITY_KEY);
        request.setSignatureScheme("xeddsa");
        SignedPreKeyView spk = new SignedPreKeyView();
        spk.setKeyId(7);
        spk.setPublicKey(SIGNED_PUBLIC_KEY);
        spk.setSignature(SIGNATURE);
        request.setSignedPreKey(spk);
        return request;
    }

    /**
     * Consumes from the Redpanda topic for up to ~10s and counts records whose payload
     * {@code messageId} matches. Returns 0 if none observed within the window.
     */
    private long countTopicEvents(String topic, String messageId) throws Exception {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:9092");
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "e2e-smoke-" + messageId);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(topic));
            long deadline = System.currentTimeMillis() + 10_000;
            long matches = 0;
            while (System.currentTimeMillis() < deadline && matches == 0) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofSeconds(1))) {
                    try {
                        JsonNode node = mapper.readTree(record.value());
                        JsonNode payload = node.get("payload");
                        if (payload != null && messageId.equals(payload.get("messageId").asText())) {
                            matches++;
                        }
                    } catch (Exception ignored) {
                        // not our event shape
                    }
                }
            }
            return matches;
        }
    }
}
