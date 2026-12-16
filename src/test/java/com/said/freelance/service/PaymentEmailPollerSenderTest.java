package com.said.freelance.service;

import jakarta.mail.Address;
import jakarta.mail.internet.InternetAddress;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentEmailPollerSenderTest {

    private static final List<String> ALLOWED = List.of("receipts@stripe.com");

    @Test
    void aDisplayNameThatLooksLikeTheAllowedAddressIsNotEnough() throws Exception {
        Address[] forged = {new InternetAddress("attacker@evil.example", "receipts@stripe.com")};

        assertFalse(PaymentEmailPoller.isTrustedSender(forged, ALLOWED),
            "Only the actual address counts, never the display name");
    }

    @Test
    void theExactAddressIsAcceptedEvenWithADisplayName() throws Exception {
        Address[] legitimate = {new InternetAddress("receipts@stripe.com", "Stripe Receipts")};

        assertTrue(PaymentEmailPoller.isTrustedSender(legitimate, ALLOWED));
    }

    @Test
    void addressComparisonIsCaseInsensitiveAndTrimsTheAllowlistEntry() throws Exception {
        Address[] address = {new InternetAddress("Receipts@Stripe.COM")};

        assertTrue(PaymentEmailPoller.isTrustedSender(address,
            List.of("  receipts@stripe.com  ")));
    }

    @Test
    void anEmptyAllowlistRejectsEveryone() throws Exception {
        Address[] address = {new InternetAddress("receipts@stripe.com")};

        assertFalse(PaymentEmailPoller.isTrustedSender(address, List.of()));
        assertFalse(PaymentEmailPoller.isTrustedSender(address, null));
        assertFalse(PaymentEmailPoller.isTrustedSender(null, ALLOWED));
    }

    @Test
    void anyOneOfSeveralFromAddressesCanMatch() throws Exception {
        Address[] addresses = {
            new InternetAddress("someone@else.example"),
            new InternetAddress("receipts@stripe.com")
        };

        assertTrue(PaymentEmailPoller.isTrustedSender(addresses, ALLOWED));
    }
}
