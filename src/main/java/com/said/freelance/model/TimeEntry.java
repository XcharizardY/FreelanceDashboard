package com.said.freelance.model;

public class TimeEntry {
    private int id;
    private String task;
    private int projectId;
    private double hours;
    private String date;
    private boolean billed;

    public TimeEntry(int id, String task, int projectId, double hours, String date, boolean billed) {
        this.id = id;
        this.task = task;
        this.projectId = projectId;
        this.hours = hours;
        this.date = date;
        this.billed = billed;
    }

    public TimeEntry(String task, int projectId, double hours, String date) {
        this(0, task, projectId, hours, date, false);
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public String getTask() { return task; }
    public int getProjectId() { return projectId; }
    public double getHours() { return hours; }
    public String getDate() { return date; }
    public boolean isBilled() { return billed; }
}