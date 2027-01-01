package com.abiodun.expaq.controller;

import com.abiodun.expaq.config.PaystackConfig;
import com.abiodun.expaq.service.IPaymentService;
import com.abiodun.expaq.service.payment.PaystackSignatureVerifier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Event;
import com.stripe.model.PaymentIntent;
import com.stripe.model.StripeObject;
import com.stripe.net.Webhook;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Payment provider webhooks. These endpoints are public; every request is checked by its
 * signature before anything is changed. Payments are matched by the provider's reference,
 * which is stored on the payment when it is created.
 *
 * Unknown events and unknown references are acknowledged with 200 so the provider does not
 * keep retrying them; a bad signature gets 401.
 */
@Slf4j
@RestController
@RequestMapping("/api/webhooks")
@RequiredArgsConstructor
public class PaymentWebhookController {

    private final IPaymentService paymentService;
    private final PaystackConfig paystackConfig;
    private final ObjectMapper objectMapper;

    @Value("${payment.webhook.secret:}")
    private String stripeWebhookSecret;

    @PostMapping("/paystack")
    public ResponseEntity<String> handlePaystackWebhook(
            @RequestHeader(value = "x-paystack-signature", required = false) String signature,
            @RequestBody String rawBody) {
        if (!PaystackSignatureVerifier.isValid(rawBody, signature, paystackConfig.getSecretKey())) {
            log.warn("Rejected Paystack webhook with an invalid signature");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid signature");
        }
        try {
            JsonNode payload = objectMapper.readTree(rawBody);
            String event = payload.path("event").asText();
            String reference = payload.path("data").path("reference").asText(null);
            if (reference == null) {
                return ResponseEntity.ok("Ignored: no reference");
            }
            switch (event) {
                case "charge.success" -> paymentService.confirmPaymentByReference(reference, reference);
                case "charge.failed" -> paymentService.failPaymentByReference(reference,
                        payload.path("data").path("gateway_response").asText("Charge failed"));
                default -> log.debug("Ignoring Paystack event {}", event);
            }
            return ResponseEntity.ok("OK");
        } catch (IllegalArgumentException e) {
            log.warn("Paystack webhook not applied: {}", e.getMessage());
            return ResponseEntity.ok("Ignored: " + e.getMessage());
        } catch (Exception e) {
            // a real failure: let Paystack retry
            log.error("Error processing Paystack webhook", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Webhook error");
        }
    }

    @PostMapping("/stripe")
    public ResponseEntity<String> handleStripeWebhook(
            @RequestHeader(value = "Stripe-Signature", required = false) String signature,
            @RequestBody String payload) {
        if (stripeWebhookSecret == null || stripeWebhookSecret.isBlank() || signature == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid signature");
        }
        Event event;
        try {
            event = Webhook.constructEvent(payload, signature, stripeWebhookSecret);
        } catch (SignatureVerificationException e) {
            log.warn("Rejected Stripe webhook with an invalid signature");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid signature");
        }
        try {
            StripeObject object = event.getDataObjectDeserializer().getObject().orElse(null);
            if (!(object instanceof PaymentIntent intent)) {
                return ResponseEntity.ok("Ignored");
            }
            switch (event.getType()) {
                case "payment_intent.succeeded" -> paymentService.confirmPaymentByReference(intent.getId(), intent.getId());
                case "payment_intent.payment_failed" -> paymentService.failPaymentByReference(intent.getId(),
                        intent.getLastPaymentError() != null ? intent.getLastPaymentError().getMessage() : "Payment failed");
                default -> log.debug("Ignoring Stripe event {}", event.getType());
            }
            return ResponseEntity.ok("OK");
        } catch (IllegalArgumentException e) {
            log.warn("Stripe webhook not applied: {}", e.getMessage());
            return ResponseEntity.ok("Ignored: " + e.getMessage());
        } catch (Exception e) {
            log.error("Error processing Stripe webhook", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Webhook error");
        }
    }
}
