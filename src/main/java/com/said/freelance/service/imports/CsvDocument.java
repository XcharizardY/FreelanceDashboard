package com.said.freelance.service.imports;

import java.util.List;

/**
 * Parsed CSV file: the header row, the data rows, and the delimiter that was
 * auto-detected. Headers are also exposed in a normalized form so
 * "Transaction ID", "transaction_id", and "TransactionID" all match.
 */
public record CsvDocument(List<String> headers,
                          List<String> normalizedHeaders,
                          List<List<String>> rows,
                          char delimiter,
                          List<String> warnings) {

    public CsvDocument {
        headers = List.copyOf(headers);
        normalizedHeaders = List.copyOf(normalizedHeaders);
        rows = rows.stream().map(List::copyOf).toList();
        warnings = List.copyOf(warnings);
    }

    /** Returns the first matching header index, or -1 when none match. */
    public int indexOf(String... aliases) {
        for (String alias : aliases) {
            String normalized = normalizeHeader(alias);
            int index = normalizedHeaders.indexOf(normalized);
            if (index >= 0) return index;
        }
        return -1;
    }

    public String header(int index) {
        return index >= 0 && index < headers.size() ? headers.get(index) : "";
    }

    public String value(List<String> row, int index) {
        if (index < 0 || index >= row.size()) return "";
        String value = row.get(index);
        return value == null ? "" : value.trim();
    }

    public static String normalizeHeader(String value) {
        if (value == null) return "";
        // Ignore parenthetical/bracketed qualifiers so headers such as
        // "Net Amount (USD)" and "Order Date [UTC]" still match their aliases.
        String base = value.replaceAll("\\([^)]*\\)", " ")
                            .replaceAll("\\[[^\\]]*]", " ");
        StringBuilder normalized = new StringBuilder(base.length());
        for (char c : base.toCharArray()) {
            if (Character.isLetterOrDigit(c)) {
                normalized.append(Character.toLowerCase(c));
            }
        }
        return normalized.toString();
    }

    /** A stable signature used to remember a manual column mapping. */
    public String headerSignature() {
        return String.join("|", normalizedHeaders);
    }
}
