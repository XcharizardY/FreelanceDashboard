package com.said.freelance.service.imports;

import com.said.freelance.dao.PlatformIncomeDao;
import com.said.freelance.model.Platform;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;

/** Reads a platform export, normalizes it, and stages it for review. */
public class PlatformImportService {

    private final PlatformIncomeDao platformIncomeDao;

    public PlatformImportService() {
        this(new PlatformIncomeDao());
    }

    public PlatformImportService(PlatformIncomeDao platformIncomeDao) {
        this.platformIncomeDao = platformIncomeDao;
    }

    public StageSummary stage(Platform platform, Path file) throws IOException, SQLException {
        CsvDocument document = CsvReader.read(file);
        PlatformCsvParser parser = parserFor(platform);
        PlatformCsvParser.ParseResult parsed = parser.parse(document, file.getFileName().toString());

        PlatformIncomeDao.StageResult staged = platformIncomeDao.stage(parsed.rows());
        platformIncomeDao.autoMatchClients();

        int importable = (int) parsed.rows().stream().filter(ParsedPlatformRow::isImportable).count();
        return new StageSummary(
            platform,
            file.getFileName().toString(),
            parsed.rows().size(),
            staged.inserted(),
            staged.updated(),
            staged.duplicates(),
            importable,
            parsed.warnings());
    }

    public PlatformCsvParser parserFor(Platform platform) {
        return switch (platform) {
            case UPWORK -> new UpworkCsvParser();
            case FIVERR -> new FiverrCsvParser();
        };
    }

    public record StageSummary(
        Platform platform,
        String fileName,
        int parsedRows,
        int newRows,
        int updatedRows,
        int duplicateRows,
        int importableRows,
        List<String> warnings) {

        public StageSummary {
            warnings = List.copyOf(warnings);
        }

        /** Existing rows whose content did not change in this import. */
        public int unchangedRows() {
            return Math.max(0, duplicateRows - updatedRows);
        }
    }
}
