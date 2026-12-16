package com.said.freelance.service.imports;

import java.io.IOException;
import java.util.List;

/** A CSV that cannot be understood, with enough context to show the user. */
public class CsvFormatException extends IOException {
    private final List<String> headers;
    private final List<String> missingFields;

    public CsvFormatException(String message, List<String> headers) {
        this(message, headers, List.of());
    }

    public CsvFormatException(String message, List<String> headers, List<String> missingFields) {
        super(message);
        this.headers = List.copyOf(headers);
        this.missingFields = List.copyOf(missingFields);
    }

    public List<String> getHeaders() { return headers; }
    public List<String> getMissingFields() { return missingFields; }
}
