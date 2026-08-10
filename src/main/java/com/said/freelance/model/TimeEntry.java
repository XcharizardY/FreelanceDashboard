package com.said.freelance.model;

public class TimeEntry {
    private int id;
    private int projectId;
    private String taskDescription;
    private double durationHours;
    private String createdAt;
    
    // UI-specific field populated via SQL JOIN
    private String projectName; 

    public TimeEntry(int id, int projectId, String taskDescription, double durationHours, String createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.taskDescription = taskDescription;
        this.durationHours = durationHours;
        this.createdAt = createdAt;
    }

    // --- Custom UI Getters used by PropertyValueFactory ---
    
    public String getDurationFormatted() {
        long h = (long) durationHours;
        long m = (long) ((durationHours - h) * 60);
        return String.format("%02d:%02d", h, m);
    }

    public String getDateFormatted() {
        // Formats "YYYY-MM-DD HH:MM:SS" to just "YYYY-MM-DD"
        if (createdAt != null && createdAt.length() >= 10) {
            return createdAt.substring(0, 10);
        }
        return createdAt;
    }

    // --- Standard Getters & Setters ---
    
    public String getProjectName() { return projectName; }
    public void setProjectName(String projectName) { this.projectName = projectName; }

    public int getId() { return id; }
    public int getProjectId() { return projectId; }
    public String getTaskDescription() { return taskDescription; }
    public double getDurationHours() { return durationHours; }
    public String getCreatedAt() { return createdAt; }
}