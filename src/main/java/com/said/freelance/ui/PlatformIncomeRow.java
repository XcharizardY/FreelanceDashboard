package com.said.freelance.ui;

import com.said.freelance.model.PlatformIncome;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;

/**
 * Table-row wrapper. The checkbox state is UI-only; the ledger row itself is
 * only changed when the user clicks Import or Ignore.
 */
public class PlatformIncomeRow {

    private final PlatformIncome income;
    private final BooleanProperty selected;

    public PlatformIncomeRow(PlatformIncome income) {
        this.income = income;
        this.selected = new SimpleBooleanProperty(income.isImportable());
    }

    public PlatformIncome getIncome() { return income; }
    public int getId() { return income.getId(); }

    public boolean isSelected() { return selected.get(); }
    public void setSelected(boolean value) { selected.set(value); }
    public BooleanProperty selectedProperty() { return selected; }

    public String getOccurredOnFormatted() { return income.getOccurredOnFormatted(); }
    public String getEntryTypeLabel() { return income.getEntryTypeLabel(); }
    public String getDescriptionDisplay() { return income.getDescriptionDisplay(); }
    public String getClientDisplay() { return income.getClientDisplay(); }

    /** Combines the CSV/matched client with the manually matched project. */
    public String getClientProjectDisplay() {
        String client = income.getClientDisplay();
        String project = income.getMatchedProjectName();
        if (project == null || project.isBlank()) return client;
        return "—".equals(client) ? project : client + " / " + project;
    }
    public String getGrossFormatted() { return income.getGrossFormatted(); }
    public String getFeeFormatted() { return income.getFeeFormatted(); }
    public String getNetFormatted() { return income.getNetFormatted(); }
    public String getStatusLabel() { return income.getStatusLabel(); }
    public String getWarning() { return income.warning(); }
}
