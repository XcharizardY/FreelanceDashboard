package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.dao.PlatformIncomeDao;
import com.said.freelance.model.Client;
import com.said.freelance.model.Platform;
import com.said.freelance.model.PlatformIncome;
import com.said.freelance.service.imports.CsvFormatException;
import com.said.freelance.service.imports.PlatformImportService;
import com.said.freelance.util.Money;
import com.said.freelance.util.UIUtils;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.stage.FileChooser;

import java.io.File;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Imports Upwork/Fiverr CSV exports into a review queue. Staging and
 * deduplication happen on disk; importing is a separate, explicit action so
 * a malformed export can never silently inflate revenue.
 */
public class ImportsController {

    @FXML private Button platformButton;
    @FXML private Button statusButton;
    @FXML private Button applyMatchButton;
    @FXML private Button importButton;
    @FXML private Button ignoreButton;
    @FXML private Button restoreButton;
    @FXML private Label lastImportLabel;
    @FXML private Label selectionLabel;
    @FXML private Label warningLabel;
    @FXML private TableView<PlatformIncomeRow> incomeTable;
    @FXML private TableColumn<PlatformIncomeRow, Boolean> includeCol;
    @FXML private TableColumn<PlatformIncomeRow, String> dateCol;
    @FXML private TableColumn<PlatformIncomeRow, String> typeCol;
    @FXML private TableColumn<PlatformIncomeRow, String> descriptionCol;
    @FXML private TableColumn<PlatformIncomeRow, String> clientCol;
    @FXML private TableColumn<PlatformIncomeRow, String> grossCol;
    @FXML private TableColumn<PlatformIncomeRow, String> feeCol;
    @FXML private TableColumn<PlatformIncomeRow, String> netCol;
    @FXML private TableColumn<PlatformIncomeRow, String> statusCol;
    @FXML private TableColumn<PlatformIncomeRow, String> warningCol;
    @FXML private Button clientMatchButton;
    @FXML private Button projectMatchButton;

    private final PlatformIncomeDao platformIncomeDao = new PlatformIncomeDao();
    private final PlatformImportService importService = new PlatformImportService(platformIncomeDao);
    private final ObservableList<PlatformIncomeRow> rows = FXCollections.observableArrayList();
    /** Remembers manual check/uncheck choices while rows are reloaded. */
    private final Map<Integer, Boolean> selectionState = new HashMap<>();

    private Platform selectedPlatform = Platform.UPWORK;
    private PlatformIncome.Status selectedStatus = PlatformIncome.Status.PENDING;

    @FXML
    public void initialize() {
        setupTable();
        setupPlatformDropdown();
        setupStatusDropdown();
        reloadReferenceData();
        loadRows();
    }

    private void setupTable() {
        includeCol.setCellValueFactory(cell -> cell.getValue().selectedProperty());
        includeCol.setCellFactory(CheckBoxTableCell.forTableColumn(includeCol));
        dateCol.setCellValueFactory(new PropertyValueFactory<>("occurredOnFormatted"));
        typeCol.setCellValueFactory(new PropertyValueFactory<>("entryTypeLabel"));
        descriptionCol.setCellValueFactory(new PropertyValueFactory<>("descriptionDisplay"));
        clientCol.setCellValueFactory(new PropertyValueFactory<>("clientProjectDisplay"));
        grossCol.setCellValueFactory(new PropertyValueFactory<>("grossFormatted"));
        feeCol.setCellValueFactory(new PropertyValueFactory<>("feeFormatted"));
        netCol.setCellValueFactory(new PropertyValueFactory<>("netFormatted"));
        statusCol.setCellValueFactory(new PropertyValueFactory<>("statusLabel"));
        warningCol.setCellValueFactory(new PropertyValueFactory<>("warning"));

        incomeTable.setItems(rows);
        incomeTable.setEditable(true);
        incomeTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        incomeTable.setPlaceholder(new Label(
            "No pending platform income. Choose a CSV export to import."));
    }

    private void setupPlatformDropdown() {
        UIUtils.populateDropdown(
            platformButton,
            List.of(Platform.values()),
            Platform::getDisplayName,
            selectedPlatform,
            platform -> {
                selectedPlatform = platform;
                loadRows();
            });
    }

    private void setupStatusDropdown() {
        UIUtils.populateDropdown(
            statusButton,
            List.of(PlatformIncome.Status.values()),
            PlatformIncome.Status::label,
            selectedStatus,
            status -> {
                selectedStatus = status;
                loadRows();
            });
    }

    private void reloadReferenceData() {
        try {
            List<Client> clients = loadClients();
            List<ProjectOption> projects = loadProjects();

            UIUtils.populateDropdown(clientMatchButton, clients, Client::getName, null, client -> { });
            UIUtils.populateDropdown(projectMatchButton, projects, ProjectOption::display, null, project -> { });
        } catch (SQLException e) {
            UIUtils.showError("Could not load clients and projects",
                "Platform income can still be imported, but matching will be unavailable. " +
                    "Close and reopen this screen to try again.");
        }
    }

    @FXML
    private void handleChooseFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose " + selectedPlatform.getDisplayName() + " CSV export");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV files", "*.csv"));
        File file = chooser.showOpenDialog(platformButton.getScene().getWindow());
        if (file == null) return;

        try {
            PlatformImportService.StageSummary summary =
                importService.stage(selectedPlatform, file.toPath());

            lastImportLabel.setText(summary.fileName() + ": " + summary.parsedRows() +
                " rows parsed · " + summary.newRows() + " new · " + summary.updatedRows() +
                " updated · " + summary.unchangedRows() + " unchanged · " +
                summary.importableRows() + " ready");
            showWarnings(summary.warnings());
            selectedStatus = PlatformIncome.Status.PENDING;
            statusButton.setText(selectedStatus.label());
            statusButton.setUserData(selectedStatus);
            loadRows();

            if (summary.newRows() == 0 && summary.updatedRows() == 0 && summary.duplicateRows() > 0) {
                UIUtils.showInfo("Nothing new to import",
                    "Every row in this file was already imported, ignored, or unchanged in the " +
                        "review queue.");
            } else if (summary.parsedRows() == 0) {
                UIUtils.showWarning("No rows found",
                    "The file was read successfully, but it did not contain any transaction rows.");
            }
        } catch (CsvFormatException e) {
            showWarnings(List.of(e.getMessage()));
            UIUtils.showError("Could not read CSV", e.getMessage());
        } catch (IOException | SQLException e) {
            UIUtils.showError("Import failed",
                "The CSV could not be imported. " + safeMessage(e));
        }
    }

    @FXML
    private void handleApplyMatch() {
        if (selectedStatus != PlatformIncome.Status.PENDING) return;
        List<PlatformIncomeRow> selected = checkedRows();
        if (selected.isEmpty()) {
            UIUtils.showWarning("No rows selected", "Tick at least one row before applying a match.");
            return;
        }

        Client client = UIUtils.getDropdownValue(clientMatchButton);
        ProjectOption project = UIUtils.getDropdownValue(projectMatchButton);
        if (client == null && project == null) {
            UIUtils.showWarning("No match chosen",
                "Choose a client or project from the dropdowns first.");
            return;
        }

        if (client != null && project != null && project.clientId() != null
                && project.clientId() != client.getId()) {
            UIUtils.showWarning("Client and project do not match",
                "The selected project belongs to " + project.clientName() +
                    ", not " + client.getName() + ". Choose a matching pair or apply only one.");
            return;
        }

        Integer clientId = client != null ? client.getId() : null;
        Integer projectId = project != null ? project.id() : null;
        if (clientId == null && project != null) clientId = project.clientId();

        try {
            platformIncomeDao.updateMatch(ids(selected), clientId, projectId);
            loadRows();
        } catch (SQLException e) {
            UIUtils.showError("Could not apply match", safeMessage(e));
        }
    }

    @FXML
    private void handleImportSelected() {
        if (selectedStatus != PlatformIncome.Status.PENDING) return;
        List<PlatformIncomeRow> selected = checkedRows();
        if (selected.isEmpty()) {
            UIUtils.showWarning("No rows selected", "Tick the rows you want to add to revenue.");
            return;
        }

        long notCounted = selected.stream()
            .filter(row -> !affectsRevenue(row.getIncome()))
            .count();
        double revenue = countedNet(selected);

        String message = "Record " + selected.size() + " row" + (selected.size() == 1 ? "" : "s") +
            " from this import?\n\nRevenue impact: " + Money.format(revenue) + ".";
        if (notCounted > 0) {
            message += "\n\n" + notCounted + " selected row" + (notCounted == 1 ? " is" : "s are") +
                " not a positive USD earning. It will be recorded for audit but will not change revenue.";
        }

        if (!UIUtils.showConfirmation("Import platform income", message)) return;

        try {
            // Matching is an explicit "Apply" action; importing a row must not
            // silently inherit whatever happens to be in the dropdown.
            List<Integer> importedIds = platformIncomeDao.markImportedIds(ids(selected), null, null);
            Set<Integer> importedSet = new HashSet<>(importedIds);
            // Report only money that actually moved to IMPORTED. A stale
            // selection can still contain rows that were ignored elsewhere.
            double recordedRevenue = selected.stream()
                .filter(row -> importedSet.contains(row.getId()))
                .map(PlatformIncomeRow::getIncome)
                .filter(this::affectsRevenue)
                .mapToDouble(PlatformIncome::getNetAmount)
                .sum();
            int skipped = selected.size() - importedIds.size();
            forgetSelection(selected);
            loadRows();
            resetMatchDropdowns();
            if (importedIds.isEmpty()) {
                UIUtils.showWarning("Nothing imported",
                    "Those rows are no longer pending. Refresh the list to see the current state.");
                return;
            }
            String resultMessage = importedIds.size() + " row" + (importedIds.size() == 1 ? "" : "s") +
                " imported. " + Money.format(recordedRevenue) + " added to revenue.";
            if (skipped > 0) {
                resultMessage += "\n\n" + skipped + " selected row" + (skipped == 1 ? " was" : "s were") +
                    " no longer pending and " + (skipped == 1 ? "was" : "were") + " skipped.";
            }
            UIUtils.showInfo("Platform income recorded", resultMessage);
        } catch (SQLException e) {
            UIUtils.showError("Could not import rows", safeMessage(e));
        }
    }

    @FXML
    private void handleIgnoreSelected() {
        if (selectedStatus != PlatformIncome.Status.PENDING) return;
        List<PlatformIncomeRow> selected = checkedRows();
        if (selected.isEmpty()) {
            UIUtils.showWarning("No rows selected", "Tick the rows you want to ignore.");
            return;
        }

        boolean confirmed = UIUtils.showConfirmation(
            "Ignore platform rows",
            "Ignore " + selected.size() + " row" + (selected.size() == 1 ? "" : "s") +
                "? They will stay out of revenue and will not reappear on re-import.");
        if (!confirmed) return;

        try {
            platformIncomeDao.markIgnored(ids(selected));
            forgetSelection(selected);
            loadRows();
            resetMatchDropdowns();
        } catch (SQLException e) {
            UIUtils.showError("Could not ignore rows", safeMessage(e));
        }
    }

    @FXML
    private void handleRestoreSelected() {
        if (selectedStatus != PlatformIncome.Status.IGNORED) return;
        List<PlatformIncomeRow> selected =
            new ArrayList<>(incomeTable.getSelectionModel().getSelectedItems());
        if (selected.isEmpty()) {
            UIUtils.showWarning("No rows selected",
                "Select one or more ignored rows in the table before restoring them.");
            return;
        }

        boolean confirmed = UIUtils.showConfirmation(
            "Restore platform rows",
            "Return " + selected.size() + " row" + (selected.size() == 1 ? "" : "s") +
                " to the pending review queue? No revenue is recorded until you import them.");
        if (!confirmed) return;

        try {
            int restored = platformIncomeDao.restorePending(ids(selected));
            loadRows();
            UIUtils.showInfo("Rows restored",
                restored + " row" + (restored == 1 ? "" : "s") + " returned to Pending.");
        } catch (SQLException e) {
            UIUtils.showError("Could not restore rows", safeMessage(e));
        }
    }

    private void loadRows() {
        try {
            List<PlatformIncome> pending = platformIncomeDao.listByStatus(
                selectedPlatform, selectedStatus);
            boolean editable = selectedStatus == PlatformIncome.Status.PENDING;
            List<PlatformIncomeRow> loaded = new ArrayList<>();
            for (PlatformIncome income : pending) {
                PlatformIncomeRow row = new PlatformIncomeRow(income);
                Boolean remembered = selectionState.get(income.getId());
                if (remembered != null) row.setSelected(remembered);
                row.selectedProperty().addListener((obs, old, value) -> {
                    selectionState.put(income.getId(), value);
                    updateSelectionLabel();
                });
                loaded.add(row);
            }
            rows.setAll(loaded);

            includeCol.setVisible(editable);
            clientMatchButton.setDisable(!editable);
            projectMatchButton.setDisable(!editable);
            applyMatchButton.setDisable(!editable);
            importButton.setDisable(!editable);
            ignoreButton.setDisable(!editable);
            boolean ignoredView = selectedStatus == PlatformIncome.Status.IGNORED;
            restoreButton.setVisible(ignoredView);
            restoreButton.setManaged(ignoredView);
            restoreButton.setDisable(!ignoredView);
            updateSelectionLabel();
        } catch (SQLException e) {
            UIUtils.showError("Could not load platform income", safeMessage(e));
        }
    }

    private void forgetSelection(List<PlatformIncomeRow> removed) {
        for (PlatformIncomeRow row : removed) selectionState.remove(row.getId());
    }

    private void updateSelectionLabel() {
        if (rows.isEmpty()) {
            selectionLabel.setText("No " + selectedStatus.label().toLowerCase() + " rows");
            return;
        }
        if (selectedStatus != PlatformIncome.Status.PENDING) {
            selectionLabel.setText(rows.size() + " " + selectedStatus.label().toLowerCase() + " row"
                + (rows.size() == 1 ? "" : "s"));
            return;
        }

        List<PlatformIncomeRow> selected = checkedRows();
        long nonUsd = selected.stream()
            .filter(row -> !"USD".equalsIgnoreCase(row.getIncome().getCurrency()))
            .count();

        String text = selected.size() + " of " + rows.size() + " selected · "
            + Money.format(countedNet(selected)) + " revenue impact";
        if (nonUsd > 0) text += " · " + nonUsd + " non-USD excluded";
        selectionLabel.setText(text);
    }

    /**
     * Revenue impact of the current selection. Only positive USD earnings are
     * counted by RevenueDao, so fees/withdrawals/refunds selected for audit do
     * not make the confirmation total misleading.
     */
    private double countedNet(List<PlatformIncomeRow> selected) {
        return selected.stream()
            .map(PlatformIncomeRow::getIncome)
            .filter(this::affectsRevenue)
            .mapToDouble(PlatformIncome::getNetAmount)
            .sum();
    }

    private boolean affectsRevenue(PlatformIncome income) {
        return income.getEntryType() == PlatformIncome.EntryType.EARNING
            && income.getNetAmount() > 0
            && "USD".equalsIgnoreCase(income.getCurrency());
    }

    private void resetMatchDropdowns() {
        UIUtils.clearDropdown(clientMatchButton);
        UIUtils.clearDropdown(projectMatchButton);
    }

    private List<PlatformIncomeRow> checkedRows() {
        return rows.stream().filter(PlatformIncomeRow::isSelected).toList();
    }

    private List<Integer> ids(List<PlatformIncomeRow> selected) {
        return selected.stream().map(PlatformIncomeRow::getId).toList();
    }

    private List<Client> loadClients() throws SQLException {
        List<Client> clients = new ArrayList<>();
        String sql = "SELECT id, name, email, company FROM clients ORDER BY name";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                clients.add(new Client(
                    rs.getInt("id"),
                    rs.getString("name"),
                    rs.getString("email"),
                    rs.getString("company")));
            }
        }
        return clients;
    }

    private List<ProjectOption> loadProjects() throws SQLException {
        List<ProjectOption> projects = new ArrayList<>();
        String sql = "SELECT p.id, p.name, p.client_id, COALESCE(c.name, 'No client') AS client_name " +
            "FROM projects p LEFT JOIN clients c ON c.id = p.client_id ORDER BY p.name";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                int clientId = rs.getInt("client_id");
                boolean noClient = rs.wasNull();
                projects.add(new ProjectOption(
                    rs.getInt("id"),
                    rs.getString("name"),
                    noClient ? null : clientId,
                    rs.getString("client_name")));
            }
        }
        return projects;
    }

    private void showWarnings(List<String> warnings) {
        if (warnings == null || warnings.isEmpty()) {
            warningLabel.setText("");
            warningLabel.setVisible(false);
            warningLabel.setManaged(false);
            return;
        }

        String text = String.join("  •  ", warnings.stream().limit(8).toList());
        if (warnings.size() > 8) {
            text += "  •  +" + (warnings.size() - 8) + " more";
        }
        warningLabel.setText(text);
        warningLabel.setVisible(true);
        warningLabel.setManaged(true);
    }

    private String safeMessage(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank()
            ? "Please try again."
            : message;
    }

    private record ProjectOption(int id, String name, Integer clientId, String clientName) {
        String display() {
            return name + " (" + clientName + ")";
        }
    }
}
