package com.said.freelance.service.imports;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsvReaderTest {

    @TempDir
    Path tempDir;

    @Test
    void readsQuotedCommasAndEmbeddedNewlines() throws IOException {
        CsvDocument document = read("""
            Date,Description,Amount
            2026-01-03,"Website, homepage","$1,234.56"
            2026-01-04,"Line one
            Line two",500.50
            """);

        assertEquals(3, document.headers().size());
        assertEquals(2, document.rows().size());
        assertEquals("Website, homepage", document.value(document.rows().get(0), 1));
        assertEquals("$1,234.56", document.value(document.rows().get(0), 2));
        assertEquals("Line one\nLine two", document.value(document.rows().get(1), 1));
    }

    @Test
    void handlesBomCrlfAndSemicolonDelimiter() throws IOException {
        CsvDocument document = read("\uFEFFDate;Amount;Description\r\n" +
            "2026-01-03;100,50;\"Test; semicolon\"\r\n");

        assertEquals(';', document.delimiter());
        assertEquals("Date", document.headers().get(0));
        assertEquals("100,50", document.value(document.rows().get(0), 1));
        assertEquals("Test; semicolon", document.value(document.rows().get(0), 2));
    }

    @Test
    void normalizesHeadersForAliasLookup() throws IOException {
        CsvDocument document = read(
            "Transaction ID,Order Date (UTC),Net Amount (USD)\nTX-1,2026-01-03,50\n");

        assertEquals(0, document.indexOf("transactionid"));
        assertEquals(1, document.indexOf("orderdate"));
        assertEquals(2, document.indexOf("netamount"));
        assertEquals(-1, document.indexOf("missing"));
    }

    @Test
    void emptyFileIsRejectedWithAUsefulMessage() {
        assertThrows(CsvFormatException.class, () -> read("   \n"));
    }

    @Test
    void duplicateHeadersProduceAWarning() throws IOException {
        CsvDocument document = read("Date,Amount,Amount\n2026-01-03,10,20\n");
        assertTrue(document.warnings().stream().anyMatch(w -> w.contains("Duplicate column")));
    }

    private CsvDocument read(String content) throws IOException {
        Path file = tempDir.resolve("test.csv");
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return CsvReader.read(file);
    }
}
