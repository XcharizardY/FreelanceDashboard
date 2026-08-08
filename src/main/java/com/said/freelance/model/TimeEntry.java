package com.said.freelance.model;

public class TimeEntry {
    private int id;
    private String task;
    private String project;
    private double hours;
    private String date;
    private boolean billed;

    /** For a brand-new entry that hasn't been saved yet. */
    public TimeEntry(String task, String project, double hours, String date) {
        this(0, task, project, hours, date, false);
    }

    /** For an entry loaded back out of the database, id included. */
    public TimeEntry(int id, String task, String project, double hours, String date, boolean billed) {
        this.id = id;
        this.task = task;
        this.project = project;
        this.hours = hours;
        this.date = date;
        this.billed = billed;
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public String getTask() { return task; }
    public String getProject() { return project; }
    public double getHours() { return hours; }
    public String getDate() { return date; }
    public boolean isBilled() { return billed; }
}
