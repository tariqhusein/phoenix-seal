package io.phoenixseal.key.web;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.phoenixseal.contracts.key.KeyBundlePublishRequest;
import io.phoenixseal.contracts.key.KeyBundleResponse;
import io.phoenixseal.key.service.KeyBundleService;
import io.phoenixseal.common.web.RequestRejectedException;

@RestController
public class KeyBundleController {

    private static final Logger LOG = LoggerFactory.getLogger(KeyBundleController.class);

    private final KeyBundleService service;

    public KeyBundleController(KeyBundleService service) {
        this.service = service;
    }

    @PutMapping("/api/v1/users/{userId}/devices/{deviceId}/keys")
    public ResponseEntity<Void> publish(@PathVariable UUID userId, @PathVariable UUID deviceId,
                                        @RequestBody KeyBundlePublishRequest request, HttpServletRequest httpRequest) {
        LOG.warn("CONTROLLER REACHED: userId={} deviceId={}", userId, deviceId);
        UUID sub = claimedUserId(httpRequest);
        if (sub == null || !sub.equals(userId)) {
            throw new RequestRejectedException(403, "forbidden", "token sub does not match path userId", null);
        }
        service.publish(userId, deviceId, request);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/v1/users/{userId}/keys")
    public KeyBundleResponse fetch(@PathVariable UUID userId) {
        return service.fetch(userId);
    }

    @GetMapping("/api/v1/testprobe")
    public String probe() {
        return "probe-ok";
    }

    private static UUID claimedUserId(HttpServletRequest request) {
        Object attribute = request.getAttribute("phoenixseal.sub");
        if (attribute == null) {
            return null;
        }
        try {
            return UUID.fromString(String.valueOf(attribute));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
