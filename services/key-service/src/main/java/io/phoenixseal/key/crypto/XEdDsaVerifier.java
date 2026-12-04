package io.phoenixseal.key.crypto;

import java.math.BigInteger;
import java.util.Base64;
import java.util.List;

import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters;
import org.bouncycastle.crypto.signers.Ed25519Signer;
import org.springframework.stereotype.Component;

import io.phoenixseal.contracts.key.KeyBundlePublishRequest;
import io.phoenixseal.contracts.problem.ProblemField;
import io.phoenixseal.common.web.RequestRejectedException;

/**
 * Verifies a signed prekey XEdDSA signature with Bouncy Castle, per ADR-0002 &#167;2.8.1.
 * XEdDSA verification is the plain Ed25519 verification equation: the signature is over the
 * 32 raw bytes of signedPreKey.publicKey, and the public key A is the identityKey converted
 * from Curve25519 Montgomery form to Edwards form.
 */
@Component
public class XEdDsaVerifier {

    private static final BigInteger P = new BigInteger("2").pow(255).subtract(new BigInteger("19"));
    private static final BigInteger ZERO = BigInteger.ZERO;
    private static final BigInteger ONE = BigInteger.ONE;

    public void verify(KeyBundlePublishRequest request) {
        byte[] identity = decodeBase64(request.getIdentityKey(), 32, "identityKey");
        byte[] signedPublicKey = decodeBase64(request.getSignedPreKey().getPublicKey(), 32, "signedPreKey.publicKey");
        byte[] signature = decodeBase64(request.getSignedPreKey().getSignature(), 64, "signedPreKey.signature");

        // 1. Canonical u: reject u >= p (this also rejects a set bit 255).
        BigInteger u = new BigInteger(1, littleEndian(identity));
        if (u.compareTo(P) >= 0) {
            throw rejected("identityKey", "non-canonical u-coordinate");
        }

        // 2. Reject identity and small-order Montgomery points.
        if (u.equals(ZERO) || u.equals(ONE) || u.equals(P.subtract(ONE))) {
            throw rejected("identityKey", "low-order Montgomery point");
        }

        // 3. y = (u - 1) / (u + 1) mod p, encoded little-endian with the high bit clear.
        BigInteger y = u.subtract(ONE).multiply(u.add(ONE).modInverse(P)).mod(P);
        byte[] edwardsPublicKey = littleEndian(fixedWidth(y, 32));

        // 4. Ed25519 verification over the 32 raw bytes of signedPreKey.publicKey.
        // BC is stricter than XEdDSA (e.g. it rejects s >= L); refusing such
        // malformed encodings is the safe direction and surfaces as 400.
        try {
            Ed25519Signer verifier = new Ed25519Signer();
            verifier.init(false, new Ed25519PublicKeyParameters(edwardsPublicKey));
            verifier.update(signedPublicKey, 0, signedPublicKey.length);
            if (!verifier.verifySignature(signature)) {
                throw rejected("signedPreKey.signature", "signature verification failed");
            }
        } catch (IllegalArgumentException e) {
            throw rejected("signedPreKey.signature", "signature verification failed");
        }
    }

    private static byte[] decodeBase64(String value, int expectedBytes, String field) {
        if (value == null) {
            throw rejected(field, "required");
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException e) {
            throw rejected(field, "malformed base64");
        }
        if (decoded.length != expectedBytes) {
            throw rejected(field, "expected " + expectedBytes + " bytes");
        }
        return decoded;
    }

    private static byte[] littleEndian(byte[] input) {
        byte[] output = new byte[input.length];
        for (int i = 0; i < input.length; i++) {
            output[i] = input[input.length - 1 - i];
        }
        return output;
    }

    private static byte[] fixedWidth(BigInteger value, int width) {
        byte[] big = value.toByteArray();
        if (big.length > width) {
            throw new IllegalStateException("value too wide");
        }
        byte[] out = new byte[width];
        System.arraycopy(big, 0, out, out.length - big.length, big.length);
        return out;
    }

    private static RequestRejectedException rejected(String field, String detail) {
        ProblemField pf = new ProblemField();
        pf.setPointer("/" + field);
        pf.setCode("invalid-format");
        pf.setDetail(detail);
        return new RequestRejectedException(400, "validation-failed", null, List.of(pf));
    }
}
