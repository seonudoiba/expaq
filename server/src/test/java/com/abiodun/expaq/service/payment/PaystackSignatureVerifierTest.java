package com.abiodun.expaq.service.payment;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PaystackSignatureVerifierTest {

    static final String KEY = "sk_test_example";
    static final String BODY = "{\"event\":\"charge.success\",\"data\":{\"reference\":\"ref_123\"}}";

    @Test
    void signatureFromTheSameKeyAndBodyIsValid() {
        String signature = PaystackSignatureVerifier.sign(BODY, KEY);
        assertThat(signature).hasSize(128); // SHA-512, hex
        assertThat(PaystackSignatureVerifier.isValid(BODY, signature, KEY)).isTrue();
        assertThat(PaystackSignatureVerifier.isValid(BODY, signature.toUpperCase(), KEY)).isTrue();
    }

    @Test
    void tamperedBodyIsRejected() {
        String signature = PaystackSignatureVerifier.sign(BODY, KEY);
        assertThat(PaystackSignatureVerifier.isValid(BODY.replace("ref_123", "ref_999"), signature, KEY)).isFalse();
    }

    @Test
    void signatureFromAnotherKeyIsRejected() {
        String signature = PaystackSignatureVerifier.sign(BODY, "sk_test_other");
        assertThat(PaystackSignatureVerifier.isValid(BODY, signature, KEY)).isFalse();
    }

    @Test
    void missingPiecesAreRejected() {
        String signature = PaystackSignatureVerifier.sign(BODY, KEY);
        assertThat(PaystackSignatureVerifier.isValid(BODY, null, KEY)).isFalse();
        assertThat(PaystackSignatureVerifier.isValid(BODY, "", KEY)).isFalse();
        assertThat(PaystackSignatureVerifier.isValid(BODY, "anything", KEY)).isFalse();
        assertThat(PaystackSignatureVerifier.isValid(BODY, signature, null)).isFalse();
        assertThat(PaystackSignatureVerifier.isValid(BODY, signature, "")).isFalse();
    }
}
