package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Client;
import com.said.freelance.model.Project;
import com.said.freelance.util.UIUtils;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.control.cell.ComboBoxTableCell;
import javafx.scene.layout.VBox;
import java.sql.*;
import java.time.LocalDate;

public class ProjectDetailController {
    @FXML private TableView<Project> projectTable;
    @FXML private TableColumn<Project, String> projectNameColumn, timelineColumn, statusColumn;
    @FXML private TableColumn<Project, Integer> clientNameColumn;
    @FXML private TableColumn<Project, Double> progressColumn;

    @FXML private TextField projectNameField, estimatedHoursField, descriptionField;
    @FXML private ComboBox<Client> clientField;
    @FXML private ComboBox<String> statusComboBox;
    @FXML private DatePicker startDatePicker, dueDatePicker;

    @FXML
    public void initialize() {
        projectTable.setEditable(true);

        projectNameColumn.setCellValueFactory(new PropertyValueFactory<>("projectName"));
        projectNameColumn.setCellFactory(TextFieldTableCell.forTableColumn());
        projectNameColumn.setOnEditCommit(event -> updateStringField("project_name", event.getNewValue(), event.getRowValue().getId()));

        clientNameColumn.setCellValueFactory(new PropertyValueFactory<>("clientId"));

        timelineColumn.setCellValueFactory(cellData -> {
            Project p = cellData.getValue();
            return new SimpleStringProperty(p.getStartDate() + " -> " + p.getDueDate());
        });

        statusColumn.setCellValueFactory(new PropertyValueFactory<>("status"));
        statusColumn.setCellFactory(ComboBoxTableCell.forTableColumn("Planning", "Active", "On Hold", "Completed"));
        statusColumn.setOnEditCommit(event -> updateStringField("status", event.getNewValue(), event.getRowValue().getId()));

        progressColumn.setCellValueFactory(new PropertyValueFactory<>("progressPercentage"));
        progressColumn.setCellFactory(column -> new TableCell<>() {
            private final ProgressBar bar = new ProgressBar();
            private final Label percentLabel = new Label();
            private final VBox layout = new VBox(2, bar, percentLabel);
            {
                bar.setMaxWidth(Double.MAX_VALUE);
                percentLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: -color-fg-muted;");
            }
            @Override
            protected void updateItem(Double item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                } else {
                    double progress = item / 100.0;
                    bar.setProgress(progress);
                    percentLabel.setText(String.format("%.1f%%", item));
                    setGraphic(layout);
                }
            }
        });

        statusComboBox.getSelectionModel().select("Active");
        startDatePicker.setValue(LocalDate.now());
        dueDatePicker.setValue(LocalDate.now().plusMonths(1));

        new Thread(this::loadAllFieldsBackground).start();
    }

    private void loadAllFieldsBackground() {
        ObservableList<Client> clients = FXCollections.observableArrayList();
        ObservableList<Project> projects = FXCollections.observableArrayList();

        try (Connection conn = DatabaseConnection.getConnection()) {
            try (ResultSet rs = conn.createStatement().executeQuery("SELECT * FROM clients ORDER BY name")) {
                while (rs.next()) {
                    clients.add(new Client(rs.getInt("id"), rs.getString("name"), rs.getString("email"), rs.getString("company"), rs.getDouble("hourly_rate")));
                }
            }
            try (ResultSet rs = conn.createStatement().executeQuery("SELECT * FROM projects ORDER BY id DESC")) {
                while (rs.next()) {
                    projects.add(new Project(
                        rs.getInt("id"), rs.getString("project_name"), rs.getInt("client_id"),
                        rs.getString("description"), rs.getString("start_date"), rs.getString("due_date"),
                        rs.getDouble("estimated_hours"), rs.getDouble("progress_percentage"), rs.getString("status")
                    ));
                }
            }
            Platform.runLater(() -> {
                clientField.setItems(clients);
                projectTable.setItems(projects);
            });
        } catch (Exception e) {
            Platform.runLater(() -> UIUtils.showDatabaseError("sync project metrics", e));
        }
    }

    private void updateStringField(String column, String value, int id) {
        String query = "UPDATE projects SET " + column + " = ? WHERE id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {
            pstmt.setString(1, value.trim());
            pstmt.setInt(2, id);
            pstmt.executeUpdate();
        } catch (Exception e) {
            UIUtils.showDatabaseError("save project data inline", e);
            loadAllFieldsBackground();
        }
    }

    @FXML
    private void handleAddProject() {
        Client activeClient = clientField.getValue();
        if (projectNameField.getText().isBlank() || activeClient == null) {
            UIUtils.showError("Required Fields Missing", "Provide title and select recipient.");
            return;
        }
        try {
            double estHours = UIUtils.parseSafeDouble(estimatedHoursField.getText(), "Estimated Hours");
            String start = startDatePicker.getValue().toString();
            String due = dueDatePicker.getValue().toString();

            String insert = "INSERT INTO projects (project_name, client_id, description, start_date, due_date, estimated_hours, progress_percentage, status) VALUES (?,?,?,?,?,?,0.0,?)";
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(insert)) {
                pstmt.setString(1, projectNameField.getText().trim());
                pstmt.setInt(2, activeClient.getId());
                pstmt.setString(3, descriptionField.getText().trim());
                pstmt.setString(4, start);
                pstmt.setString(5, due);
                pstmt.setDouble(6, estHours);
                pstmt.setString(7, statusComboBox.getValue());
                pstmt.executeUpdate();

                projectNameField.clear(); descriptionField.clear(); estimatedHoursField.clear();
                new Thread(this::loadAllFieldsBackground).start();
            }
        } catch (Exception e) {
            UIUtils.showDatabaseError("append project tracking entry", e);
        }
    }

    @FXML
    private void handleDeleteProject() {
        Project selected = projectTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            UIUtils.showError("Selection missing", "Please specify target model execution path.");
            return;
        }
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement delete = conn.prepareStatement("DELETE FROM projects WHERE id = ?")) {
            delete.setInt(1, selected.getId());
            delete.executeUpdate();
            new Thread(this::loadAllFieldsBackground).start();
        } catch (Exception e) {
            UIUtils.showDatabaseError("clean database rows safely", e);
        }
    }
}