package com.said.freelance.model;

public class Invoice {
    private int id;
    private String clientName;
    private String status;
    private double amount;

    /** For a brand-new invoice that hasn't been saved yet. */
    public Invoice(String clientName, double amount, String status) {
        this(0, clientName, amount, status);
    }

    public Invoice(int id, String clientName, double amount, String status) {
        this.id = id;
        this.clientName = clientName;
        this.amount = amount;
        this.status = status;
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public String getClientName() { return clientName; }
    public double getAmount() { return amount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
