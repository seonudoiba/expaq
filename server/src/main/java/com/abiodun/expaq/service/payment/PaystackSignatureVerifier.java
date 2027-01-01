package com.abiodun.expaq.service.payment;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Paystack signs each webhook with an HMAC-SHA512 of the raw request body, keyed with
 * the account's secret key, and sends it hex-encoded in the x-paystack-signature header.
 */
public final class PaystackSignatureVerifier {

    private PaystackSignatureVerifier() {}

    public static boolean isValid(String rawBody, String signature, String secretKey) {
        if (rawBody == null || signature == null || signature.isBlank() || secretKey == null || secretKey.isBlank()) {
            return false;
        }
        String expected = sign(rawBody, secretKey);
        // constant-time comparison
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                signature.trim().toLowerCase().getBytes(StandardCharsets.UTF_8));
    }

    public static String sign(String rawBody, String secretKey) {
        try {
            Mac mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(secretKey.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            return HexFormat.of().formatHex(mac.doFinal(rawBody.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA512 is not available", e);
        }
    }
}
