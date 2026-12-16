package com.said.freelance.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Local, non-sensitive settings used for estimates and client reports. */
public final class FreelanceSettings {
    public static final String HOURLY_RATE_PROPERTY = "freelance.hourlyRate";
    public static final double DEFAULT_HOURLY_RATE = 100.0;
    private static final Path SETTINGS_PATH = Path.of("config", "freelance.properties");

    private FreelanceSettings() {}

    /**
     * Uses a JVM property first, then config/freelance.properties, and finally
     * a visible $100/hr local default. Invalid values never block the app.
     */
    public static double standardHourlyRate() {
        String configured = System.getProperty(HOURLY_RATE_PROPERTY);
        if (configured == null || configured.isBlank()) {
            configured = readFileValue();
        }
        try {
            double rate = com.said.freelance.util.Money.parse(configured).orElse(DEFAULT_HOURLY_RATE);
            return Double.isFinite(rate) && rate > 0 ? rate : DEFAULT_HOURLY_RATE;
        } catch (RuntimeException e) {
            return DEFAULT_HOURLY_RATE;
        }
    }

    private static String readFileValue() {
        if (!Files.isRegularFile(SETTINGS_PATH)) return null;
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(SETTINGS_PATH)) {
            properties.load(input);
            return properties.getProperty("hourly.rate");
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
    }
}
