package com.said.freelance.service;

import com.said.freelance.dao.PaymentEventDao;
import io.javalin.Javalin;
import io.javalin.http.Context;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * QA-only local sandbox for manually exercising the payment reconciliation
 * logic (malformed JSON, negative/overstated amounts, bad signatures,
 * unknown invoices, out-of-order states) without touching a real payment
 * gateway or the production IMAP path.
 *
 * Never exposed publicly: binds to 127.0.0.1 only, and only starts at all
 * when explicitly enabled (see start()). It is NOT how real payments reach
 * this app - that's PaymentEmailPoller. Do not tunnel this port with ngrok
 * or anything similar; it exists purely for localhost curl/Postman testing.
 */
public class PaymentWebhookSandbox {

    public static final String ENABLE_FLAG = "payment.qa.sandbox";
    public static final String ENABLE_ENV = "PAYMENT_QA_SANDBOX";
    public static final String PORT_PROPERTY = "payment.qa.port";
    public static final String SECRET_PROPERTY = "payment.qa.secret";
    public static final String SECRET_ENV = "PAYMENT_QA_SECRET";
    private static final int DEFAULT_PORT = 7000;

    private final PaymentEventDao paymentEventDao = new PaymentEventDao();
    private Javalin app;

    /**
     * Starts the sandbox only when explicitly enabled, either with
     * -Dpayment.qa.sandbox=true or the PAYMENT_QA_SANDBOX=true environment
     * variable. The environment-variable path matters because the
     * javafx-maven-plugin forks the app JVM, so a plain
     * `mvn javafx:run -Dpayment.qa.sandbox=true` does not reach it. The
     * `qa-sandbox` Maven profile and the README cover the supported ways.
     *
     * Does nothing otherwise - the sandbox is opt-in, never on by default.
     */
    public void startIfEnabled() {
        if (app != null || !isEnabled()) {
            return;
        }

        if (configuredSecret() == null) {
            System.err.println("PaymentWebhookSandbox: not starting because no QA secret is set. " +
                "Provide -D" + SECRET_PROPERTY + "=... or the " + SECRET_ENV +
                " environment variable. A default secret is never used.");
            return;
        }

        int port = Integer.getInteger(PORT_PROPERTY, DEFAULT_PORT);
        Javalin sandbox = null;

        try {
            // Register routes before starting: Javalin only guarantees route
            // registration on a server that hasn't started yet.
            sandbox = Javalin.create();
            sandbox.get("/qa/health", ctx -> ctx.json(Map.of("status", "ok", "note", "local QA sandbox only")));
            sandbox.post("/qa/mock-webhook", this::handleMockWebhook);
            sandbox.start("127.0.0.1", port);
            app = sandbox;

            System.out.println("PaymentWebhookSandbox: listening on http://127.0.0.1:" + port +
                " (localhost only - QA traffic only, never a real payment source)");
        } catch (RuntimeException e) {
            // The sandbox is QA-only: a port conflict or Javalin startup
            // failure must never prevent the actual desktop app from running.
            app = null;
            if (sandbox != null) {
                try {
                    sandbox.stop();
                } catch (RuntimeException ignored) {
                    // The server may never have finished starting - nothing to stop.
                }
            }
            System.err.println("PaymentWebhookSandbox: could not start - " + e.getMessage());
        }
    }

    private boolean isEnabled() {
        return "true".equalsIgnoreCase(System.getProperty(ENABLE_FLAG))
            || "true".equalsIgnoreCase(System.getenv(ENABLE_ENV));
    }

    public void stop() {
        if (app != null) {
            app.stop();
            app = null;
        }
    }

    private void handleMockWebhook(Context ctx) {
        String rawBody = ctx.body();
        String signature = ctx.header("X-Signature");

        if (!validSignature(rawBody, signature)) {
            ctx.status(401).json(Map.of("error", "invalid signature"));
            return;
        }

        MockPayload payload;
        try {
            payload = ctx.bodyAsClass(MockPayload.class);
        } catch (Exception e) {
            ctx.status(400).json(Map.of("error", "malformed JSON payload"));
            return;
        }

        if (payload.invoiceNumber() == null || payload.invoiceNumber().isBlank() || payload.amount() == null) {
            ctx.status(400).json(Map.of("error", "invoiceNumber and amount are required"));
            return;
        }

        // Check for a provided messageId; fallback to random UUID if absent.
        String syntheticId = (payload.messageId() != null && !payload.messageId().isBlank())
            ? payload.messageId()
            : "qa-" + UUID.randomUUID();
        PaymentEventDao.RecordResult result = paymentEventDao.recordEvent(
            payload.invoiceNumber(), payload.amount(), "USD", "QA_SANDBOX", syntheticId, rawBody);

        if (result.event() == null) {
            ctx.status(500).json(Map.of("error", "could not record event"));
            return;
        }

        // A replayed message is an idempotent success, never a second payment.
        if (!result.inserted()) {
            ctx.status(200).json(Map.of("status", "DUPLICATE", "note", "messageId already processed"));
            return;
        }

        switch (result.event().getStatus()) {
            case "MATCHED" -> ctx.status(200).json(Map.of("status", "MATCHED", "invoicePaid", result.invoiceMatched()));
            case "PARTIAL" -> ctx.status(200).json(Map.of("status", "PARTIAL", "note", "amount below invoice total, invoice left unpaid"));
            case "UNMATCHED" -> ctx.status(404).json(Map.of("status", "UNMATCHED", "error", "no invoice with that number"));
            case "REJECTED" -> ctx.status(422).json(Map.of("status", "REJECTED",
                "error", "amount invalid, exceeds the remaining balance, or the invoice is already paid"));
            default -> ctx.status(200).json(Map.of("status", result.event().getStatus()));
        }
    }

    /**
     * Purely local test scaffolding - verifies X-Signature is
     * HMAC-SHA256(rawBody, secret) hex-encoded, so the sandbox also
     * exercises "what happens on a bad/missing signature" the same shape
     * of check a real gateway integration would need. The secret is a
     * plain JVM property (-Dpayment.qa.secret=...) since this never leaves
     * localhost; don't reuse this pattern for anything internet-facing.
     */
    static String configuredSecret() {
        String property = System.getProperty(SECRET_PROPERTY);
        if (property != null && !property.isBlank()) return property;
        String environment = System.getenv(SECRET_ENV);
        if (environment != null && !environment.isBlank()) return environment;
        return null;
    }

    private boolean validSignature(String body, String signature) {
        String secret = configuredSecret();
        return secret != null && matchesSignature(body, signature, secret);
    }

    /**
     * Compares hex signatures in constant time. The signature is still a
     * local-only QA control, but timing-safe comparison costs nothing.
     */
    static boolean matchesSignature(String body, String signature, String secret) {
        if (signature == null || signature.isBlank() || secret == null || secret.isBlank()) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] computed = mac.doFinal((body == null ? "" : body).getBytes(StandardCharsets.UTF_8));
            byte[] expected = HexFormat.of().formatHex(computed).getBytes(StandardCharsets.US_ASCII);
            byte[] provided = signature.trim().toLowerCase(Locale.ROOT)
                .getBytes(StandardCharsets.US_ASCII);
            return MessageDigest.isEqual(expected, provided);
        } catch (Exception e) {
            return false;
        }
    }

    public record MockPayload(String invoiceNumber, Double amount, String messageId) {}
}
