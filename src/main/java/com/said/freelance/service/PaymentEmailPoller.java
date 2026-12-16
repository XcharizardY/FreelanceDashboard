package com.said.freelance.service;

import com.said.freelance.config.PaymentEmailConfig;
import com.said.freelance.dao.PaymentEventDao;
import com.said.freelance.model.PaymentEvent;
import jakarta.mail.*;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.search.*;
import javafx.concurrent.ScheduledService;
import javafx.concurrent.Task;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;

/**
 * Production payment-reconciliation path: pull-based IMAP polling instead
 * of a pushed webhook, since a desktop app has no stable public address and
 * isn't always running (see architecture discussion). Opens the mailbox
 * READ-ONLY - it never marks messages \Seen or otherwise mutates the user's
 * inbox; idempotency instead comes from PaymentEventDao's UNIQUE(message_id)
 * constraint, so re-scanning the same window on every poll is safe.
 *
 * Mirrors DocumentWatcherService: a ScheduledService whose Task does all
 * the IO (including the DB write) on a background thread, returning only
 * what's new so DashboardController's onSucceeded (already on the FX
 * thread) can toast it.
 */
public class PaymentEmailPoller extends ScheduledService<List<PaymentEvent>> {

    // Bounds every scan to a recent window instead of the whole mailbox
    // history - keeps each poll fast and avoids re-walking years of mail.
    private static final int LOOKBACK_DAYS = 30;

    private final PaymentEventDao paymentEventDao = new PaymentEventDao();

    @Override
    protected Task<List<PaymentEvent>> createTask() {
        return new Task<>() {
            @Override
            protected List<PaymentEvent> call() {
                PaymentEmailConfig config = PaymentEmailConfig.load();
                if (!config.isConfigured()) {
                    return List.of(); // Not set up yet - quietly do nothing.
                }
                return pollOnce(config);
            }
        };
    }

    private List<PaymentEvent> pollOnce(PaymentEmailConfig config) {
        List<PaymentEvent> newlyRecorded = new ArrayList<>();

        java.util.Properties props = new java.util.Properties();
        props.put("mail.store.protocol", "imaps");
        props.put("mail.imaps.host", config.getHost());
        props.put("mail.imaps.port", String.valueOf(config.getPort()));
        props.put("mail.imaps.ssl.enable", "true");
        props.put("mail.imaps.connectiontimeout", "10000");
        props.put("mail.imaps.timeout", "10000");

        Session session = Session.getInstance(props);

        try (Store store = session.getStore("imaps")) {
            store.connect(config.getHost(), config.getUsername(), config.getAppPassword());

            Folder inbox = store.getFolder("INBOX");
            inbox.open(Folder.READ_ONLY);
            try {
                SearchTerm term = buildSearchTerm(config);
                Message[] messages = inbox.search(term);

                for (Message message : messages) {
                    processMessage(message, newlyRecorded, config);
                }
            } finally {
                inbox.close(false);
            }
        } catch (MessagingException e) {
            // Bad credentials, network hiccup, provider rate limit, etc. -
            // log and let the next scheduled cycle try again rather than
            // crashing the background service.
            System.err.println("PaymentEmailPoller: " + e.getMessage());
        }

        return newlyRecorded;
    }

    private SearchTerm buildSearchTerm(PaymentEmailConfig config) {
        Date since = Date.from(
            LocalDate.now().minusDays(LOOKBACK_DAYS).atStartOfDay(ZoneId.systemDefault()).toInstant());
        SearchTerm dateTerm = new ReceivedDateTerm(ComparisonTerm.GE, since);

        SearchTerm term = dateTerm;
        if (config.getSubjectContains() != null && !config.getSubjectContains().isBlank()) {
            term = new AndTerm(term, new SubjectTerm(config.getSubjectContains()));
        }
        // Sender filtering is deliberately NOT done with FromStringTerm here.
        // IMAP's string search can match the display name, so a forged
        // "receipts@stripe.com" display name would pass. The exact address
        // comparison in processMessage is the authoritative check.
        return term;
    }

    private void processMessage(Message message, List<PaymentEvent> newlyRecorded,
                                PaymentEmailConfig config) {
        try {
            if (!isTrustedSender(message, config)) {
                return;
            }

            String subject = message.getSubject();
            String body = extractText(message);
            String messageId = firstHeader(message, "Message-ID");
            if (messageId == null) {
                // Extremely unusual for real mail, but without a stable id
                // we can't dedupe safely - skip rather than risk double-counting.
                return;
            }

            Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(subject, body);
            if (parsed.isEmpty()) {
                return;
            }

            PaymentReceiptParser.ParsedPayment payment = parsed.get();
            // Full receipt bodies are personal mail. Keep them out of the
            // database unless the user explicitly opts in for debugging.
            String rawReceipt = config.isStoreRawReceipt() ? body : null;
            PaymentEventDao.RecordResult result = paymentEventDao.recordEvent(
                payment.invoiceNumber(), payment.amount(), "IMAP", messageId, rawReceipt);

            if (result.inserted()) {
                newlyRecorded.add(result.event());
            }
        } catch (Exception e) {
            // A single malformed message must not abort the whole poll or
            // stop ScheduledService from running the next cycle.
            System.err.println("PaymentEmailPoller: could not read message - " + e.getMessage());
        }
    }

    private boolean isTrustedSender(Message message, PaymentEmailConfig config) {
        try {
            return isTrustedSender(message.getFrom(), config.getSenderFilters());
        } catch (MessagingException e) {
            return false;
        }
    }

    /**
     * Exact address comparison. The display name is ignored entirely, so a
     * message from attacker@evil.example with the personal name
     * "receipts@stripe.com" cannot pass the allowlist.
     */
    static boolean isTrustedSender(Address[] from, List<String> allowedAddresses) {
        if (from == null || allowedAddresses == null || allowedAddresses.isEmpty()) {
            return false;
        }
        for (Address address : from) {
            if (address instanceof InternetAddress internetAddress) {
                String email = internetAddress.getAddress();
                if (email == null) continue;
                for (String allowed : allowedAddresses) {
                    if (allowed != null && email.equalsIgnoreCase(allowed.trim())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private String firstHeader(Message message, String name) throws MessagingException {
        String[] values = message.getHeader(name);
        return (values != null && values.length > 0) ? values[0] : null;
    }

    /** Flattens a (possibly multipart) message down to its plain-text content. */
    private String extractText(Message message) {
        try {
            return extractText(message.getContent());
        } catch (Exception e) {
            return "";
        }
    }

    private String extractText(Object content) throws Exception {
        if (content instanceof String s) {
            return s;
        }
        if (content instanceof Multipart multipart) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart part = multipart.getBodyPart(i);
                Object partContent = part.getContent();
                if (part.isMimeType("text/plain") || part.isMimeType("text/html")) {
                    sb.append(extractText(partContent)).append("\n");
                } else if (partContent instanceof Multipart nested) {
                    sb.append(extractText(nested)).append("\n");
                }
            }
            return sb.toString();
        }
        return "";
    }
}
