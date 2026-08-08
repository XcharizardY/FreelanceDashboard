package com.said.freelance.model;

public class Invoice {
    private int id;
    private int clientId;
    private double amount;
    private String status;
    private String dateCreated;

    public Invoice(int id, int clientId, double amount, String status, String dateCreated) {
        this.id = id;
        this.clientId = clientId;
        this.amount = amount;
        this.status = status;
        this.dateCreated = dateCreated;
    }

    public Invoice(int clientId, double amount, String status, String dateCreated) {
        this(0, clientId, amount, status, dateCreated);
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public int getClientId() { return clientId; }
    public double getAmount() { return amount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getDateCreated() { return dateCreated; }
}