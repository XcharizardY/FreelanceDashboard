package com.said.freelance.service.imports;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Small RFC 4180 CSV reader. This intentionally avoids a new dependency so
 * the offline Maven build (`mvn -o`) keeps working, while still handling the
 * things real platform exports contain: UTF-8 BOMs, CRLF, quoted commas,
 * escaped quotes, and embedded newlines.
 */
public final class CsvReader {

    private CsvReader() {}

    public static CsvDocument read(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        List<String> warnings = new ArrayList<>();

        String text = new String(bytes, StandardCharsets.UTF_8);
        if (text.indexOf('\uFFFD') >= 0) {
            // A Windows-1252 export (common from older browser downloads)
            // is better recovered than shown as replacement characters.
            text = new String(bytes, Charset.forName("windows-1252"));
            warnings.add("The file was not valid UTF-8; it was read as Windows-1252.");
        }
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        if (text.isBlank()) {
            throw new CsvFormatException("The CSV file is empty.", List.of());
        }

        char delimiter = detectDelimiter(text);
        List<List<String>> allRows = parse(text, delimiter, warnings);
        if (allRows.isEmpty()) {
            throw new CsvFormatException("The CSV file has no header row.", List.of());
        }

        List<String> headers = allRows.get(0);
        List<String> normalized = new ArrayList<>(headers.size());
        for (String header : headers) {
            normalized.add(CsvDocument.normalizeHeader(header));
        }
        for (int i = 0; i < normalized.size(); i++) {
            String header = normalized.get(i);
            if (header.isEmpty()) continue;
            if (normalized.subList(0, i).contains(header)) {
                warnings.add("Duplicate column header: " + headers.get(i));
            }
        }

        List<List<String>> rows = new ArrayList<>();
        for (int i = 1; i < allRows.size(); i++) {
            List<String> row = allRows.get(i);
            if (row.stream().allMatch(value -> value == null || value.isBlank())) continue;
            rows.add(row);
        }

        return new CsvDocument(headers, normalized, rows, delimiter, warnings);
    }

    private static char detectDelimiter(String text) {
        String firstLine = firstNonEmptyLine(text);
        int commas = countOutsideQuotes(firstLine, ',');
        int semicolons = countOutsideQuotes(firstLine, ';');
        int tabs = countOutsideQuotes(firstLine, '\t');

        if (tabs > commas && tabs > semicolons) return '\t';
        if (semicolons > commas) return ';';
        return ',';
    }

    private static String firstNonEmptyLine(String text) {
        StringBuilder line = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
                line.append(c);
            } else if ((c == '\n' || c == '\r') && !inQuotes) {
                if (!line.toString().isBlank()) return line.toString();
                line.setLength(0);
            } else {
                line.append(c);
            }
        }
        return line.toString();
    }

    private static int countOutsideQuotes(String line, char target) {
        int count = 0;
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (c == target && !inQuotes) {
                count++;
            }
        }
        return count;
    }

    private static List<List<String>> parse(String text, char delimiter, List<String> warnings) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);

            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else if (c == '\r') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                    field.append('\n');
                } else {
                    field.append(c);
                }
                continue;
            }

            if (c == '"' && field.toString().isBlank()) {
                field.setLength(0);
                inQuotes = true;
            } else if (c == delimiter) {
                row.add(field.toString());
                field.setLength(0);
            } else if (c == '\r' || c == '\n') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                row.add(field.toString());
                field.setLength(0);
                addRow(rows, row);
                row = new ArrayList<>();
            } else {
                field.append(c);
            }
        }

        if (inQuotes) {
            warnings.add("A quoted field was not closed at the end of the file.");
        }
        if (field.length() > 0 || !row.isEmpty()) {
            row.add(field.toString());
            addRow(rows, row);
        }
        return rows;
    }

    private static void addRow(List<List<String>> rows, List<String> row) {
        if (row.stream().allMatch(value -> value == null || value.isBlank())) return;
        rows.add(row);
    }
}
