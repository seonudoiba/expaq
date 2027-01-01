package com.abiodun.expaq.controller;

import com.abiodun.expaq.config.PaystackConfig;
import com.abiodun.expaq.service.IPaymentService;
import com.abiodun.expaq.service.payment.PaystackSignatureVerifier;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentWebhookControllerTest {

    static final String KEY = "sk_test_example";

    @Mock IPaymentService paymentService;
    PaymentWebhookController controller;

    @BeforeEach
    void setUp() {
        PaystackConfig config = new PaystackConfig();
        config.setSecretKey(KEY);
        controller = new PaymentWebhookController(paymentService, config, new ObjectMapper());
    }

    private static String event(String name, String reference) {
        return "{\"event\":\"" + name + "\",\"data\":{\"reference\":\"" + reference + "\",\"gateway_response\":\"Declined\"}}";
    }

    @Test
    void forgedPaystackWebhookIsRejectedAndChangesNothing() {
        String body = event("charge.success", "ref_123");

        ResponseEntity<String> response = controller.handlePaystackWebhook("forged", body);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(paymentService);
    }

    @Test
    void missingSignatureIsRejected() {
        ResponseEntity<String> response = controller.handlePaystackWebhook(null, event("charge.success", "ref_123"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(paymentService);
    }

    @Test
    void signedChargeSuccessConfirmsThePaymentByReference() {
        String body = event("charge.success", "ref_123");

        ResponseEntity<String> response = controller.handlePaystackWebhook(PaystackSignatureVerifier.sign(body, KEY), body);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(paymentService).confirmPaymentByReference("ref_123", "ref_123");
    }

    @Test
    void signedChargeFailedMarksThePaymentFailed() {
        String body = event("charge.failed", "ref_123");

        controller.handlePaystackWebhook(PaystackSignatureVerifier.sign(body, KEY), body);

        verify(paymentService).failPaymentByReference("ref_123", "Declined");
    }

    @Test
    void unknownReferenceIsAcknowledgedSoPaystackStopsRetrying() {
        String body = event("charge.success", "ref_unknown");
        when(paymentService.confirmPaymentByReference(anyString(), anyString()))
                .thenThrow(new IllegalArgumentException("No payment with reference ref_unknown"));

        ResponseEntity<String> response = controller.handlePaystackWebhook(PaystackSignatureVerifier.sign(body, KEY), body);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void unexpectedErrorReturns500SoPaystackRetries() {
        String body = event("charge.success", "ref_123");
        when(paymentService.confirmPaymentByReference(anyString(), anyString()))
                .thenThrow(new RuntimeException("database down"));

        ResponseEntity<String> response = controller.handlePaystackWebhook(PaystackSignatureVerifier.sign(body, KEY), body);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @Test
    void otherEventsAreIgnored() {
        String body = event("transfer.success", "ref_123");

        ResponseEntity<String> response = controller.handlePaystackWebhook(PaystackSignatureVerifier.sign(body, KEY), body);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        verifyNoInteractions(paymentService);
    }

    @Test
    void stripeWebhookWithoutAConfiguredSecretIsRejected() {
        ResponseEntity<String> response = controller.handleStripeWebhook("t=1,v1=abc", "{}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(paymentService);
    }
}
