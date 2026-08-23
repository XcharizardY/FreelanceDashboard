package com.said.freelance.model;

/**
 * A non-billable time proposal produced by the optional local window tracker.
 * It becomes an official TimeEntry only after a user explicitly approves it.
 */
public class TimeSuggestion {
    private final int id;
    private final Integer projectId;
    private final String sourceWindow;
    private final String suggestedDescription;
    private final double durationHours;
    private final String startedAt;
    private final String endedAt;
    private String projectName;

    public TimeSuggestion(int id, Integer projectId, String sourceWindow, String suggestedDescription,
                          double durationHours, String startedAt, String endedAt) {
        this.id = id;
        this.projectId = projectId;
        this.sourceWindow = sourceWindow;
        this.suggestedDescription = suggestedDescription;
        this.durationHours = durationHours;
        this.startedAt = startedAt;
        this.endedAt = endedAt;
    }

    public int getId() { return id; }
    public Integer getProjectId() { return projectId; }
    public String getSourceWindow() { return sourceWindow; }
    public String getSuggestedDescription() { return suggestedDescription; }
    public double getDurationHours() { return durationHours; }
    public String getStartedAt() { return startedAt; }
    public String getEndedAt() { return endedAt; }
    public String getProjectName() { return projectName == null || projectName.isBlank() ? "Unassigned" : projectName; }
    public void setProjectName(String projectName) { this.projectName = projectName; }

    public String getDurationFormatted() {
        long totalMinutes = Math.round(durationHours * 60);
        return String.format("%02d:%02d", totalMinutes / 60, totalMinutes % 60);
    }

    public String getCapturedAtFormatted() {
        return endedAt != null && endedAt.length() >= 16 ? endedAt.substring(0, 16) : endedAt;
    }
}
