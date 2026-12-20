package com.frontline.tickets.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * SHA-256 of a request's canonical form. Storing the hash rather than the request means the
 * idempotency store never keeps a second copy of the buyer's personal data.
 */
public record RequestFingerprint(String sha256Hex) {

    private static final String ALGORITHM = "SHA-256";
    private static final Pattern SHA_256_HEX = Pattern.compile("[0-9a-f]{64}");

    public RequestFingerprint {
        if (sha256Hex == null || !SHA_256_HEX.matcher(sha256Hex).matches()) {
            throw new IllegalArgumentException("Not a lowercase SHA-256 hex digest: " + sha256Hex);
        }
    }

    public static RequestFingerprint of(String canonicalRequest) {
        byte[] digest = sha256().digest(canonicalRequest.getBytes(StandardCharsets.UTF_8));
        return new RequestFingerprint(HexFormat.of().formatHex(digest));
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance(ALGORITHM);
        } catch (NoSuchAlgorithmException missing) {
            // Every Java platform must ship SHA-256, so reaching here means a broken runtime.
            throw new IllegalStateException(ALGORITHM + " is not available on this JVM", missing);
        }
    }
}
