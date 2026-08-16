package com.said.freelance.model;

public class Project {
    private int id;
    private String name;
    private int clientId;
    private String status;
    private String description;
    private Double estimatedHours;

    public Project(int id, String name, int clientId, String status, String description, Double estimatedHours) {
        this.id = id;
        this.name = name;
        this.clientId = clientId;
        this.status = status;
        this.description = description;
        this.estimatedHours = estimatedHours;
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public int getClientId() { return clientId; }
    public void setClientId(int clientId) { this.clientId = clientId; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public Double getEstimatedHours() { return estimatedHours; }
    public void setEstimatedHours(Double estimatedHours) { this.estimatedHours = estimatedHours; }
    
    @Override
    public String toString() {
        return name; 
    }
}