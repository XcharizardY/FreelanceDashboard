package com.said.freelance.model;

public class Project {
    private int id;
    private String projectName;
    private String clientName;
    private double budget;
    private String status;

    /** For a brand-new project that hasn't been saved yet. */
    public Project(String projectName, String clientName, double budget, String status) {
        this(0, projectName, clientName, budget, status);
    }

    /** For a project loaded back out of the database, id included. */
    public Project(int id, String projectName, String clientName, double budget, String status) {
        this.id = id;
        this.projectName = projectName;
        this.clientName = clientName;
        this.budget = budget;
        this.status = status;
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public String getProjectName() { return projectName; }
    public String getClientName() { return clientName; }
    public double getBudget() { return budget; }
    public String getStatus() { return status; }

    @Override
    public String toString() { return projectName; }
}
