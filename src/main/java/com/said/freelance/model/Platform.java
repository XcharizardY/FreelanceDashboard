package com.said.freelance.model;

import java.util.Locale;

/** A marketplace whose earnings can be imported into the dashboard. */
public enum Platform {
    UPWORK("Upwork"),
    FIVERR("Fiverr");

    private final String displayName;

    Platform(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }

    public static Platform from(String value) {
        if (value == null) throw new IllegalArgumentException("Platform is required");
        try {
            return Platform.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unsupported platform: " + value, e);
        }
    }

    @Override
    public String toString() {
        return displayName;
    }
}
