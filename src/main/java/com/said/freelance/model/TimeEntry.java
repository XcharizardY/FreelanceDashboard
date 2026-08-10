package com.said.freelance.model;

public class TimeEntry {
    private int id;
    private String task;
    private int projectId;
    private double hours;
    private String date;
    private String notes;
    private boolean isBillable;
    private boolean billed;

    public TimeEntry(int id, String task, int projectId, double hours, String date, String notes, boolean isBillable, boolean billed) {
        this.id = id;
        this.task = task;
        this.projectId = projectId;
        this.hours = hours;
        this.date = date;
        this.notes = notes;
        this.isBillable = isBillable;
        this.billed = billed;
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public String getTask() { return task; }
    public int getProjectId() { return projectId; }
    public double getHours() { return hours; }
    public String getDate() { return date; }
    public String getNotes() { return notes; }
    public boolean isBillable() { return isBillable; }
    public boolean isBilled() { return billed; }
}