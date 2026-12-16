package com.said.freelance.service;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmailTextExtractorTest {

    @Test
    void anHtmlOnlyReceiptIsConvertedAndParsed() throws Exception {
        MimeMessage message = message(
            "<html><body><p>Amount paid: $550.00</p>" +
                "<p>Invoice INV-2026-001</p></body></html>",
            "text/html; charset=UTF-8");

        String text = EmailTextExtractor.extract(message);

        assertFalse(text.contains("<p>"), text);
        Optional<PaymentReceiptParser.ParsedPayment> parsed =
            PaymentReceiptParser.parse("Payment received", text);
        assertTrue(parsed.isPresent(), text);
        assertEquals(550.00, parsed.get().amount(), 0.001);
        assertEquals("INV-2026-001", parsed.get().invoiceNumber());
    }

    @Test
    void thePlainAlternativeWinsOverTheHtmlSibling() throws Exception {
        MimeMultipart alternative = new MimeMultipart("alternative");

        MimeBodyPart plain = new MimeBodyPart();
        plain.setText("Amount paid: $100.00\nInvoice INV-2026-002", "UTF-8");
        alternative.addBodyPart(plain);

        MimeBodyPart html = new MimeBodyPart();
        html.setContent("<p>Amount paid: $999.00</p><p>Invoice INV-2026-002</p>",
            "text/html; charset=UTF-8");
        alternative.addBodyPart(html);

        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        message.setContent(alternative, "multipart/alternative");
        message.saveChanges();

        String text = EmailTextExtractor.extract(message);

        assertTrue(text.contains("$100.00"), text);
        assertFalse(text.contains("$999.00"), text);
    }

    @Test
    void htmlEntitiesInlineTagsAndTableCellsBecomeReadableText() {
        String text = EmailTextExtractor.htmlToText(
            "<table><tr><td>You <b>received</b></td><td>$550.00&nbsp;USD</td></tr></table>");

        assertTrue(text.contains("You received"), text);
        assertTrue(text.contains("$550.00 USD"), text);
        assertFalse(text.contains("<"), text);
        assertFalse(text.contains("&nbsp;"), text);
    }

    @Test
    void scriptStyleAndTitleContentIsDropped() {
        String text = EmailTextExtractor.htmlToText(
            "<html><head><title>Receipt</title><style>p{color:red}</style></head>" +
                "<body><script>alert('x')</script><p>Amount paid: $550.00</p></body></html>");

        assertTrue(text.contains("Amount paid: $550.00"), text);
        assertFalse(text.contains("color:red"), text);
        assertFalse(text.contains("alert"), text);
        assertFalse(text.contains("Receipt"), text);
    }

    @Test
    void brokenHtmlStillYieldsTheAmount() {
        String text = EmailTextExtractor.htmlToText(
            "<p>Amount paid: $550.00<p>Invoice INV-2026-003");

        assertTrue(text.contains("Amount paid: $550.00"), text);
        assertTrue(text.contains("Invoice INV-2026-003"), text);
    }

    @Test
    void nestedMultipartContentIsFlattened() throws Exception {
        MimeMultipart alternative = new MimeMultipart("alternative");
        MimeBodyPart plain = new MimeBodyPart();
        plain.setText("Amount paid: $550.00\nInvoice INV-2026-004", "UTF-8");
        alternative.addBodyPart(plain);

        MimeMultipart mixed = new MimeMultipart("mixed");
        MimeBodyPart nested = new MimeBodyPart();
        nested.setContent(alternative, "multipart/alternative");
        mixed.addBodyPart(nested);

        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        message.setContent(mixed, "multipart/mixed");
        message.saveChanges();

        String text = EmailTextExtractor.extract(message);

        assertTrue(text.contains("Amount paid: $550.00"), text);
        assertTrue(text.contains("INV-2026-004"), text);
    }

    private static MimeMessage message(String content, String mimeType) throws Exception {
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        message.setContent(content, mimeType);
        message.saveChanges();
        return message;
    }
}
