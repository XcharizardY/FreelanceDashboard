package com.said.freelance.config;

import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentEmailConfigTest {

    @Test
    void aCompleteConfigurationWithASenderFilterIsEnabled() {
        PaymentEmailConfig config = PaymentEmailConfig.fromProperties(properties(
            "sender.filter=receipts@stripe.com"));

        assertTrue(config.isConfigured());
        assertFalse(config.isStoreRawReceipt(), "Raw bodies must be opt-in");
    }

    @Test
    void anEmptySenderFilterDisablesPollingInsteadOfAcceptingEveryone() {
        PaymentEmailConfig config = PaymentEmailConfig.fromProperties(properties("sender.filter="));

        assertFalse(config.isConfigured());
    }

    @Test
    void missingCredentialsDisablePolling() {
        Properties props = properties("sender.filter=receipts@stripe.com");
        props.remove("imap.app_password");

        assertFalse(PaymentEmailConfig.fromProperties(props).isConfigured());
    }

    @Test
    void rawReceiptStorageIsOptIn() {
        PaymentEmailConfig config = PaymentEmailConfig.fromProperties(properties(
            "sender.filter=receipts@stripe.com\nstore.raw.receipt=true"));

        assertTrue(config.isStoreRawReceipt());
    }

    @Test
    void spfAndDkimAreRequiredByDefault() {
        PaymentEmailConfig config = PaymentEmailConfig.fromProperties(properties(
            "sender.filter=receipts@stripe.com"));

        assertTrue(config.isRequireAuthPass());
        assertEquals("", config.getAuthservId());
    }

    @Test
    void authRequirementCanBeDisabledForProvidersWithoutTheHeader() {
        PaymentEmailConfig config = PaymentEmailConfig.fromProperties(properties(
            "sender.filter=receipts@stripe.com\nauth.require.pass=false"));

        assertFalse(config.isRequireAuthPass());
    }

    @Test
    void theExpectedAuthservIdIsTrimmed() {
        PaymentEmailConfig config = PaymentEmailConfig.fromProperties(properties(
            "sender.filter=receipts@stripe.com\nauth.authserv.id=  mx.google.com  "));

        assertEquals("mx.google.com", config.getAuthservId());
    }

    private Properties properties(String extra) {
        Properties props = new Properties();
        props.setProperty("imap.host", "imap.example.com");
        props.setProperty("imap.port", "993");
        props.setProperty("imap.username", "me@example.com");
        props.setProperty("imap.app_password", "app-password");
        for (String line : extra.split("\n")) {
            int equals = line.indexOf('=');
            if (equals > 0) {
                props.setProperty(line.substring(0, equals), line.substring(equals + 1));
            }
        }
        return props;
    }
}
