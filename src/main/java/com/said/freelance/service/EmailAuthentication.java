package com.said.freelance.service;

import java.util.Locale;

/**
 * Evaluates the receiving mail provider's {@code Authentication-Results}
 * header. This does not verify cryptographic signatures itself; it trusts the
 * mailbox provider (Gmail, Outlook, a company mail server) that already did
 * SPF/DKIM/DMARC. Requiring both SPF and DKIM pass closes the spoofed-sender
 * gap left by an address allowlist alone.
 *
 * <p>The first header is used because the receiving provider prepends its
 * result; older or sender-supplied headers are below it. Set an expected
 * authserv-id to reject a forged header from a server that does not add its
 * own.</p>
 */
public final class EmailAuthentication {

    private EmailAuthentication() {}

    public record Result(boolean passed, String reason) {}

    public static Result evaluate(String[] authenticationResults, String expectedAuthservId) {
        if (authenticationResults == null || authenticationResults.length == 0) {
            return new Result(false, "no Authentication-Results header");
        }
        String header = authenticationResults[0];
        if (header == null || header.isBlank()) {
            return new Result(false, "empty Authentication-Results header");
        }

        if (expectedAuthservId != null && !expectedAuthservId.isBlank()) {
            String normalized = header.stripLeading().toLowerCase(Locale.ROOT);
            String expected = expectedAuthservId.trim().toLowerCase(Locale.ROOT);
            if (!normalized.startsWith(expected)) {
                return new Result(false,
                    "Authentication-Results was not added by " + expectedAuthservId.trim());
            }
            if (normalized.length() > expected.length()) {
                char next = normalized.charAt(expected.length());
                if (!Character.isWhitespace(next) && next != ';' && next != '(') {
                    return new Result(false,
                        "Authentication-Results was not added by " + expectedAuthservId.trim());
                }
            }
        }

        boolean spfPass = false;
        boolean dkimPass = false;
        boolean dmarcSeen = false;
        boolean dmarcFail = false;

        for (String segment : header.split(";")) {
            String token = segment.strip().toLowerCase(Locale.ROOT);
            if (token.startsWith("spf=")) {
                spfPass |= "pass".equals(resultValue(token, "spf="));
            } else if (token.startsWith("dkim=")) {
                dkimPass |= "pass".equals(resultValue(token, "dkim="));
            } else if (token.startsWith("dmarc=")) {
                dmarcSeen = true;
                dmarcFail |= "fail".equals(resultValue(token, "dmarc="));
            }
        }

        if (!spfPass) {
            return new Result(false, "SPF did not pass");
        }
        if (!dkimPass) {
            return new Result(false, "DKIM did not pass");
        }
        if (dmarcFail) {
            return new Result(false, "DMARC failed");
        }
        return new Result(true, dmarcSeen ? "SPF, DKIM, and DMARC passed" : "SPF and DKIM passed");
    }

    /** Reads the first token after "spf=" / "dkim=" / "dmarc=". */
    private static String resultValue(String token, String prefix) {
        String rest = token.substring(prefix.length()).strip();
        int end = 0;
        while (end < rest.length()) {
            char c = rest.charAt(end);
            if (Character.isWhitespace(c) || c == '(' || c == ';') break;
            end++;
        }
        return rest.substring(0, end);
    }
}
