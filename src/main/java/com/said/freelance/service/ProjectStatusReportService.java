package com.said.freelance.service;

import com.said.freelance.config.FreelanceSettings;
import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.dao.ProjectDocumentDao;
import com.said.freelance.model.Project;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

/** Produces a ready-to-paste Markdown update from the current local project data. */
public class ProjectStatusReportService {
    private final ProjectDocumentDao documentDao = new ProjectDocumentDao();

    public String build(Project project) throws SQLException {
        documentDao.ensureSchema();
        double hourlyRate = FreelanceSettings.standardHourlyRate();
        double hoursThisWeek = scalarDouble(
            "SELECT COALESCE(SUM(duration_hours), 0) FROM time_entries " +
            "WHERE project_id = ? AND date(created_at) >= date('now', '-' || ((CAST(strftime('%w', 'now') AS INTEGER) + 6) % 7) || ' days')",
            project.getId()
        );
        double unbilledHours = scalarDouble(
            "SELECT COALESCE(SUM(duration_hours), 0) FROM time_entries " +
            "WHERE project_id = ? AND invoice_id IS NULL AND billed_at IS NULL",
            project.getId()
        );
        InvoiceSummary paidInvoices = paidInvoicesForProject(project.getId());
        String clientName = clientNameFor(project.getId());
        List<DocumentSummary> recentDocuments = recentDocumentsFor(project.getId());

        LocalDate weekStart = LocalDate.now().with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
        StringBuilder report = new StringBuilder();
        report.append("# Project Status: ").append(clean(project.getName())).append("\n\n");
        report.append("**Client:** ").append(clientName == null ? "Unassigned" : clean(clientName)).append("  \n");
        report.append("**Status:** ").append(clean(project.getStatus())).append("  \n");
        report.append("**Reporting week:** ").append(weekStart.format(DateTimeFormatter.ISO_DATE)).append(" onward\n\n");

        report.append("## Delivery\n");
        report.append("- Time logged this week: **").append(formatHours(hoursThisWeek)).append(" hrs**\n");
        report.append("- Unbilled tracked time: **").append(formatHours(unbilledHours)).append(" hrs** ");
        report.append("(estimated ").append(formatCurrency(unbilledHours * hourlyRate)).append(" at ")
            .append(formatCurrency(hourlyRate)).append("/hr)\n\n");

        report.append("## Billing\n");
        report.append("- Paid invoices covering this project: **").append(paidInvoices.count()).append("** ");
        report.append("(").append(formatCurrency(paidInvoices.total())).append(")\n\n");

        report.append("## Recently Ingested Documents\n");
        if (recentDocuments.isEmpty()) {
            report.append("- No documents have been ingested for this project yet.\n");
        } else {
            for (DocumentSummary document : recentDocuments) {
                report.append("- ").append(clean(document.fileName()));
                if (document.category() != null && !document.category().isBlank()) {
                    report.append(" (").append(clean(document.category())).append(")");
                }
                if (document.createdAt() != null && document.createdAt().length() >= 10) {
                    report.append(" - ").append(document.createdAt(), 0, 10);
                }
                report.append("\n");
            }
        }

        if (project.getDescription() != null && !project.getDescription().isBlank()) {
            report.append("\n## Scope Reminder\n").append(clean(project.getDescription())).append("\n");
        }
        return report.toString();
    }

    private double scalarDouble(String sql, int projectId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, projectId);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? rows.getDouble(1) : 0;
            }
        }
    }

    private InvoiceSummary paidInvoicesForProject(int projectId) throws SQLException {
        // Allocate a multi-project invoice's amount proportionally by tracked
        // hours, matching HomeController's pipeline calculation. Summing the
        // full invoice amount for every project it touches would overstate
        // each project's paid total.
        String sql = "SELECT COUNT(DISTINCT i.id), " +
                     "COALESCE(SUM(CASE WHEN totals.total_hours > 0 " +
                     "THEN i.amount * t.duration_hours / totals.total_hours ELSE 0 END), 0) " +
                     "FROM invoices i " +
                     "JOIN time_entries t ON t.invoice_id = i.id AND t.project_id = ? " +
                     "JOIN (SELECT invoice_id, SUM(duration_hours) AS total_hours FROM time_entries " +
                     "      WHERE invoice_id IS NOT NULL GROUP BY invoice_id) totals ON totals.invoice_id = i.id " +
                     "WHERE i.status = 'Paid'";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, projectId);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? new InvoiceSummary(rows.getInt(1), rows.getDouble(2)) : new InvoiceSummary(0, 0);
            }
        }
    }

    private String clientNameFor(int projectId) throws SQLException {
        String sql = "SELECT COALESCE(c.company, c.name) FROM projects p LEFT JOIN clients c ON c.id = p.client_id WHERE p.id = ?";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, projectId);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? rows.getString(1) : null;
            }
        }
    }

    private List<DocumentSummary> recentDocumentsFor(int projectId) throws SQLException {
        List<DocumentSummary> documents = new ArrayList<>();
        String sql = "SELECT file_name, category, created_at FROM project_documents WHERE project_id = ? " +
                     "ORDER BY created_at DESC LIMIT 5";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, projectId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    documents.add(new DocumentSummary(rows.getString(1), rows.getString(2), rows.getString(3)));
                }
            }
        }
        return documents;
    }

    private static String formatHours(double hours) { return String.format("%.1f", hours); }
    private static String formatCurrency(double amount) { return com.said.freelance.util.Money.format(amount); }
    private static String clean(String value) { return value == null ? "Unspecified" : value.replace('\r', ' ').replace('\n', ' ').trim(); }

    private record InvoiceSummary(int count, double total) {}
    private record DocumentSummary(String fileName, String category, String createdAt) {}
}
