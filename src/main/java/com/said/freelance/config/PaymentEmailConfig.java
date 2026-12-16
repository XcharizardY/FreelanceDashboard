package com.said.freelance.config;

import java.io.FileInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

/**
 * Loads IMAP polling settings from config/payment-email.properties, which
 * is NOT checked into version control (see .gitignore) since it holds a
 * mailbox app password. See config/payment-email.properties.example for
 * the template.
 *
 * Deliberately fails soft: if the file is missing or incomplete,
 * isConfigured() just returns false and PaymentEmailPoller quietly does
 * nothing each cycle, rather than the app crashing on startup because
 * someone hasn't set up email polling yet.
 */
public class PaymentEmailConfig {

    private static final String CONFIG_PATH = "config/payment-email.properties";

    private final String host;
    private final int port;
    private final String username;
    private final String appPassword;
    private final List<String> senderFilters;
    private final String subjectContains;
    private final boolean storeRawReceipt;
    private final boolean requireAuthPass;
    private final String authservId;
    private final boolean configured;

    private PaymentEmailConfig(String host, int port, String username, String appPassword,
                                List<String> senderFilters, String subjectContains,
                                boolean storeRawReceipt, boolean requireAuthPass,
                                String authservId, boolean configured) {
        this.host = host;
        this.port = port;
        this.username = username;
        this.appPassword = appPassword;
        this.senderFilters = senderFilters;
        this.subjectContains = subjectContains;
        this.storeRawReceipt = storeRawReceipt;
        this.requireAuthPass = requireAuthPass;
        this.authservId = authservId;
        this.configured = configured;
    }

    public static PaymentEmailConfig load() {
        Properties props = new Properties();
        try (FileInputStream in = new FileInputStream(CONFIG_PATH)) {
            props.load(in);
        } catch (IOException | IllegalArgumentException e) {
            // No config file yet (or an unreadable one) - polling is simply
            // off until the user creates a valid file.
            return new PaymentEmailConfig(null, 993, null, null, List.of(), null,
                false, true, "", false);
        }

        return fromProperties(props);
    }

    static PaymentEmailConfig fromProperties(Properties props) {
        String host = props.getProperty("imap.host", "imap.gmail.com");
        int port = parsePort(props.getProperty("imap.port"), 993);
        String username = props.getProperty("imap.username");
        String appPassword = props.getProperty("imap.app_password");
        String senderFilterRaw = props.getProperty("sender.filter", "");
        String subjectContains = props.getProperty("subject.contains", "Payment Received");
        boolean storeRawReceipt = Boolean.parseBoolean(
            props.getProperty("store.raw.receipt", "false"));
        boolean requireAuthPass = Boolean.parseBoolean(
            props.getProperty("auth.require.pass", "true"));
        String authservId = props.getProperty("auth.authserv.id", "").trim();

        List<String> senderFilters = senderFilterRaw.isBlank()
            ? List.of()
            : Arrays.stream(senderFilterRaw.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();

        // An empty sender filter means "accept any sender", which defeats the
        // whole point of this check. Treat it as not configured instead.
        boolean configured = host != null && !host.isBlank()
            && username != null && !username.isBlank()
            && appPassword != null && !appPassword.isBlank()
            && !senderFilters.isEmpty();

        return new PaymentEmailConfig(host, port, username, appPassword, senderFilters,
            subjectContains, storeRawReceipt, requireAuthPass, authservId, configured);
    }

    private static int parsePort(String raw, int fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        try {
            int port = Integer.parseInt(raw.trim());
            return (port > 0 && port <= 65535) ? port : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public boolean isConfigured() { return configured; }
    public String getHost() { return host; }
    public int getPort() { return port; }
    public String getUsername() { return username; }
    public String getAppPassword() { return appPassword; }
    public List<String> getSenderFilters() { return senderFilters; }
    public String getSubjectContains() { return subjectContains; }
    public boolean isStoreRawReceipt() { return storeRawReceipt; }
    public boolean isRequireAuthPass() { return requireAuthPass; }
    public String getAuthservId() { return authservId; }
}
