package com.said.freelance.model;

public class Project {
    private int id;
    private String projectName;
    private int clientId;
    private String description;
    private String startDate;
    private String dueDate;
    private double estimatedHours;
    private double progressPercentage;
    private String status;

    public Project(int id, String projectName, int clientId, String description, String startDate, String dueDate, double estimatedHours, double progressPercentage, String status) {
        this.id = id;
        this.projectName = projectName;
        this.clientId = clientId;
        this.description = description;
        this.startDate = startDate;
        this.dueDate = dueDate;
        this.estimatedHours = estimatedHours;
        this.progressPercentage = progressPercentage;
        this.status = status;
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public String getProjectName() { return projectName; }
    public int getClientId() { return clientId; }
    public String getDescription() { return description; }
    public String getStartDate() { return startDate; }
    public String getDueDate() { return dueDate; }
    public double getEstimatedHours() { return estimatedHours; }
    public double getProgressPercentage() { return progressPercentage; }
    public String getStatus() { return status; }
}