package com.said.freelance.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmailAuthenticationTest {

    private static final String GMAIL_PASS = "mx.google.com;\n" +
        " dkim=pass header.i=@stripe.com header.s=selector;\n" +
        " spf=pass (google.com: domain of receipts@stripe.com designates 1.2.3.4) " +
        "smtp.mailfrom=receipts@stripe.com;\n" +
        " dmarc=pass (p=REJECT sp=REJECT dis=NONE) header.from=stripe.com";

    private static final String OUTLOOK_PASS =
        "spf=pass (sender IP is 1.2.3.4) smtp.mailfrom=stripe.com; " +
        "dkim=pass (signature was verified) header.d=stripe.com; " +
        "dmarc=pass action=none header.from=stripe.com; compauth=pass reason=100";

    @Test
    void gmailStylePassIsAccepted() {
        EmailAuthentication.Result result =
            EmailAuthentication.evaluate(new String[]{GMAIL_PASS}, "mx.google.com");

        assertTrue(result.passed(), result.reason());
    }

    @Test
    void outlookStylePassWithoutAuthservIdIsAccepted() {
        EmailAuthentication.Result result =
            EmailAuthentication.evaluate(new String[]{OUTLOOK_PASS}, "");

        assertTrue(result.passed(), result.reason());
    }

    @Test
    void aMissingHeaderIsRejected() {
        assertFalse(EmailAuthentication.evaluate(null, "").passed());
        assertFalse(EmailAuthentication.evaluate(new String[0], "").passed());
        assertFalse(EmailAuthentication.evaluate(new String[]{""}, "").passed());
    }

    @Test
    void spfFailIsRejected() {
        String header = "mx.google.com; dkim=pass header.d=stripe.com; " +
            "spf=fail smtp.mailfrom=evil.example; dmarc=pass";

        EmailAuthentication.Result result =
            EmailAuthentication.evaluate(new String[]{header}, "");

        assertFalse(result.passed());
        assertEquals("SPF did not pass", result.reason());
    }

    @Test
    void dkimFailIsRejected() {
        String header = "mx.google.com; dkim=fail header.d=stripe.com; " +
            "spf=pass smtp.mailfrom=stripe.com; dmarc=pass";

        EmailAuthentication.Result result =
            EmailAuthentication.evaluate(new String[]{header}, "");

        assertFalse(result.passed());
        assertEquals("DKIM did not pass", result.reason());
    }

    @Test
    void dmarcFailIsRejectedEvenWhenSpfAndDkimPass() {
        String header = "mx.google.com; dkim=pass header.d=stripe.com; " +
            "spf=pass smtp.mailfrom=stripe.com; dmarc=fail header.from=stripe.com";

        EmailAuthentication.Result result =
            EmailAuthentication.evaluate(new String[]{header}, "");

        assertFalse(result.passed());
        assertEquals("DMARC failed", result.reason());
    }

    @Test
    void onePassingDkimSignatureIsEnough() {
        String header = "mx.google.com; dkim=fail header.d=old.example; " +
            "dkim=pass header.d=stripe.com; spf=pass smtp.mailfrom=stripe.com; dmarc=pass";

        assertTrue(EmailAuthentication.evaluate(new String[]{header}, "").passed());
    }

    @Test
    void softfailAndLookalikeMethodsDoNotCountAsPass() {
        String softfail = "mx.google.com; dkim=pass; spf=softfail";
        String lookalikes = "mx.google.com; xspf=pass; xdkim=pass";

        assertFalse(EmailAuthentication.evaluate(new String[]{softfail}, "").passed());
        assertFalse(EmailAuthentication.evaluate(new String[]{lookalikes}, "").passed());
    }

    @Test
    void theTopmostHeaderWins() {
        String[] headers = {
            "mx.google.com; dkim=fail; spf=fail",
            "mx.google.com; dkim=pass; spf=pass"
        };

        assertFalse(EmailAuthentication.evaluate(headers, "").passed(),
            "A forged lower header must not replace the receiving provider's verdict");
    }

    @Test
    void anExpectedAuthservIdMustMatchTheTopmostHeader() {
        assertTrue(EmailAuthentication.evaluate(
            new String[]{GMAIL_PASS}, "mx.google.com").passed());
        assertTrue(EmailAuthentication.evaluate(
            new String[]{"   MX.GOOGLE.COM; " + OUTLOOK_PASS}, "mx.google.com").passed());

        EmailAuthentication.Result wrongServer =
            EmailAuthentication.evaluate(new String[]{GMAIL_PASS}, "mx.example.com");
        assertFalse(wrongServer.passed());
        assertTrue(wrongServer.reason().contains("mx.example.com"), wrongServer.reason());
    }

    @Test
    void anAuthservIdPrefixLookalikeIsRejected() {
        String forged = "mx.google.com.evil; spf=pass; dkim=pass; dmarc=pass";

        assertFalse(EmailAuthentication.evaluate(
            new String[]{forged}, "mx.google.com").passed());
    }
}
