package com.said.freelance.service.imports;

import com.said.freelance.model.Platform;

import java.util.List;

/** Converts one platform's CSV export into normalized ledger rows. */
public interface PlatformCsvParser {

    Platform platform();

    ParseResult parse(CsvDocument document, String sourceFile) throws CsvFormatException;

    record ParseResult(List<ParsedPlatformRow> rows, List<String> warnings) {
        public ParseResult {
            rows = List.copyOf(rows);
            warnings = List.copyOf(warnings);
        }
    }
}
