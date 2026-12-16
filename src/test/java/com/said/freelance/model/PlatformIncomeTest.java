package com.said.freelance.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlatformIncomeTest {

    @Test
    void usdAmountsUseTheAppCurrencyFormat() {
        PlatformIncome income = income("USD");

        assertEquals("$100.00", income.getGrossFormatted());
        assertEquals("$20.00", income.getFeeFormatted());
        assertEquals("$80.00", income.getNetFormatted());
        assertTrue(income.isImportable());
    }

    @Test
    void nonUsdAmountsShowTheirCodeAndAreNotImportable() {
        PlatformIncome income = income("EUR");

        assertEquals("100.00 EUR", income.getGrossFormatted());
        assertEquals("20.00 EUR", income.getFeeFormatted());
        assertEquals("80.00 EUR", income.getNetFormatted());
        assertFalse(income.isImportable());
        assertTrue(income.warning().contains("EUR"));
    }

    private PlatformIncome income(String currency) {
        return new PlatformIncome(
            1,
            Platform.UPWORK,
            "TX-1",
            PlatformIncome.EntryType.EARNING,
            "2026-01-03",
            "Homepage",
            "Acme",
            "CTR-1",
            100.0,
            20.0,
            80.0,
            currency,
            PlatformIncome.Status.PENDING,
            null,
            null,
            null,
            null,
            null);
    }
}
