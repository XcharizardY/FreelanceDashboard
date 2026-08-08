package com.said.freelance.model;

public class Project {
    private int id;
    private String projectName;
    private int clientId;
    private double budget;
    private String status;

    public Project(int id, String projectName, int clientId, double budget, String status) {
        this.id = id;
        this.projectName = projectName;
        this.clientId = clientId;
        this.budget = budget;
        this.status = status;
    }

    public Project(String projectName, int clientId, double budget, String status) {
        this(0, projectName, clientId, budget, status);
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public String getProjectName() { return projectName; }
    public int getClientId() { return clientId; }
    public double getBudget() { return budget; }
    public String getStatus() { return status; }

    @Override
    public String toString() { return projectName; }
}