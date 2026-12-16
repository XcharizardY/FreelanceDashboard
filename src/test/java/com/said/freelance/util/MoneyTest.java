package com.said.freelance.util;

import org.junit.jupiter.api.Test;

import java.util.Locale;
import java.util.OptionalDouble;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MoneyTest {

    @Test
    void parsesWholeAndDecimalAmounts() {
        assertAmount(500, "500");
        assertAmount(500.50, "500.50");
        assertAmount(500.50, "500,50");
    }

    @Test
    void parsesGroupingAndDecimalSeparators() {
        assertAmount(1234.56, "$1,234.56");
        assertAmount(1234.56, "1.234,56");
        assertAmount(1234567.89, "1,234,567.89");
    }

    @Test
    void aLeadingZeroCommaIsADecimalFractionNotAGroupedAmount() {
        assertAmount(0.5, "0,500");
        assertAmount(0.5, "0,50");
        // The normal thousands-grouping rule still applies when the integer
        // part is not all zeros.
        assertAmount(1500, "1,500");
    }

    @Test
    void rejectsAmountsAboveTheHardCap() {
        assertAmount(100_000_000d, "100000000");
        assertFalse(Money.parse("100000000.01").isPresent());
        assertFalse(Money.parse("999999999999").isPresent());
    }

    @Test
    void rejectsGarbageInsteadOfSilentlyReturningZero() {
        assertFalse(Money.parse("abc").isPresent());
        assertFalse(Money.parse("500 USD").isPresent());
        assertFalse(Money.parse("1e309").isPresent());
        assertFalse(Money.parse("").isPresent());
        assertFalse(Money.parse(null).isPresent());
    }

    @Test
    void displaysTheSameCurrencyRegardlessOfMachineLocale() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            assertEquals("$1,234.50", Money.format(1234.5));
            assertEquals("$500.00", Money.format(500));
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    void roundsToCentsWithHalfUp() {
        assertEquals(10.01, Money.round(10.005));
        assertEquals(10.00, Money.round(9.999));
        assertEquals(0, Money.round(Double.NaN));
    }

    private void assertAmount(double expected, String input) {
        OptionalDouble parsed = Money.parse(input);
        assertTrue(parsed.isPresent(), "Expected to parse: " + input);
        assertEquals(expected, parsed.getAsDouble(), 0.0001, input);
    }
}
