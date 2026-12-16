package com.said.freelance.service;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentWebhookSandboxTest {

    private static final String SECRET = "a-test-secret-that-is-not-a-default";

    @Test
    void aCorrectHmacIsAcceptedRegardlessOfHexCase() throws Exception {
        String body = "{\"invoiceNumber\":\"INV-2026-001\",\"amount\":550.00}";
        String signature = sign(body, SECRET);

        assertTrue(PaymentWebhookSandbox.matchesSignature(body, signature, SECRET));
        assertTrue(PaymentWebhookSandbox.matchesSignature(
            body, signature.toUpperCase(), SECRET));
    }

    @Test
    void aSignatureFromAnotherSecretOrBodyIsRejected() throws Exception {
        String body = "{\"invoiceNumber\":\"INV-2026-001\",\"amount\":550.00}";

        assertFalse(PaymentWebhookSandbox.matchesSignature(
            body, sign(body, "wrong-secret"), SECRET));
        assertFalse(PaymentWebhookSandbox.matchesSignature(
            body, sign(body + " ", SECRET), SECRET));
    }

    @Test
    void aMissingSignatureOrSecretIsRejected() throws Exception {
        String body = "{}";

        assertFalse(PaymentWebhookSandbox.matchesSignature(body, null, SECRET));
        assertFalse(PaymentWebhookSandbox.matchesSignature(body, "", SECRET));
        assertFalse(PaymentWebhookSandbox.matchesSignature(body, sign(body, SECRET), null));
        assertFalse(PaymentWebhookSandbox.matchesSignature(body, sign(body, SECRET), " "));
    }

    private String sign(String body, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(
            mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    }
}
