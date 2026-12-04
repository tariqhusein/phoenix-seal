package io.phoenixseal.key;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;

import org.junit.jupiter.api.Test;

import io.phoenixseal.contracts.key.KeyBundlePublishRequest;
import io.phoenixseal.contracts.key.SignedPreKeyView;
import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.key.crypto.XEdDsaVerifier;

/**
 * Unit tests for {@link XEdDsaVerifier} using known-answer vectors generated with
 * Bouncy Castle. No Testcontainers needed; constructs {@link KeyBundlePublishRequest}
 * objects directly.
 */
class XEdDsaVerifierTest {

    // Known-answer vector generated with Bouncy Castle: XEdDSA over the 32 raw bytes of
    // signedPreKey.publicKey, identityKey converted from Curve25519 Montgomery to Edwards.
    private static final String IDENTITY_KEY = "lSfuaoAUbm0v1SqOTYpDAyHtWafETHmCR//1lvgoyjQ=";
    private static final String SIGNED_PUBLIC_KEY = "WHRpPgIjsSz4GnIcs7jKwVUuALbUfnL0X3dZLyW05BI=";
    private static final String SIGNATURE = "PTgo2od/K8uXFTdCtYAMugeFBSUMyLdvIU5BnlX1nCi9k9ilPGhj/2cVIWqKJyAZaLX70aBDD3Ogr1tTGX9XAA==";

    private XEdDsaVerifier verifier() {
        return new XEdDsaVerifier();
    }

    private static KeyBundlePublishRequest validBundle() {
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

    private static String flipLastChar(String base64) {
        byte[] bytes = Base64.getDecoder().decode(base64);
        bytes[bytes.length - 1] ^= 0xFF;
        return Base64.getEncoder().encodeToString(bytes);
    }

    @Test
    void validKnownAnswerVectorPasses() {
        verifier().verify(validBundle());
    }

    @Test
    void flippedMessageIsRejected() {
        KeyBundlePublishRequest request = validBundle();
        request.getSignedPreKey().setPublicKey(flipLastChar(SIGNED_PUBLIC_KEY));
        assertThatThrownBy(() -> verifier().verify(request))
            .isInstanceOf(RequestRejectedException.class)
            .extracting(throwable -> ((RequestRejectedException) throwable).getStatus())
            .isEqualTo(400);
    }

    @Test
    void flippedSignatureIsRejected() {
        KeyBundlePublishRequest request = validBundle();
        request.getSignedPreKey().setSignature(flipLastChar(SIGNATURE));
        assertThatThrownBy(() -> verifier().verify(request))
            .isInstanceOf(RequestRejectedException.class)
            .extracting(throwable -> ((RequestRejectedException) throwable).getStatus())
            .isEqualTo(400);
    }

    @Test
    void nonCanonicalUIsRejected() {
        KeyBundlePublishRequest request = validBundle();
        byte[] identity = Base64.getDecoder().decode(IDENTITY_KEY);
        identity[31] |= 0x80; // non-canonical u (bit 255 set -> u >= p)
        request.setIdentityKey(Base64.getEncoder().encodeToString(identity));
        assertThatThrownBy(() -> verifier().verify(request))
            .isInstanceOf(RequestRejectedException.class)
            .extracting(throwable -> ((RequestRejectedException) throwable).getStatus())
            .isEqualTo(400);
    }
}
