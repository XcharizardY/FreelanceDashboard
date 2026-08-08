package com.said.freelance.model;

public class Client {
    private int id;
    private String name;
    private String email;
    private String company;
    private double hourlyRate;

    /** For a brand-new client that hasn't been saved yet — the database assigns the id on insert. */
    public Client(String name, String email, String company, double hourlyRate) {
        this(0, name, email, company, hourlyRate);
    }

    /** For a client loaded back out of the database, id included. */
    public Client(int id, String name, String email, String company, double hourlyRate) {
        this.id = id;
        this.name = name;
        this.email = email;
        this.company = company;
        this.hourlyRate = hourlyRate;
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public String getName() { return name; }
    public String getEmail() { return email; }
    public String getCompany() { return company; }
    public double getHourlyRate() { return hourlyRate; }

    @Override
    public String toString() { return name; }
}
