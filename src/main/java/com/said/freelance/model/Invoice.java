package com.said.freelance.model;

import com.said.freelance.util.Money;

public class Invoice {
    private int id;
    private String invoiceNumber;
    private int clientId;
    private double amount;
    private String issueDate;
    private String status;
    
    // UI-specific field populated via SQL JOIN
    private String clientName;

    public Invoice(int id, String invoiceNumber, int clientId, double amount, String issueDate, String status) {
        this.id = id;
        this.invoiceNumber = invoiceNumber;
        this.clientId = clientId;
        this.amount = amount;
        this.issueDate = issueDate;
        this.status = status;
    }

    // --- Custom UI Getters used by PropertyValueFactory ---
    
    public String getAmountFormatted() {
        return Money.format(amount);
    }

    // --- Standard Getters & Setters ---
    
    public String getClientName() { return clientName; }
    public void setClientName(String clientName) { this.clientName = clientName; }

    public int getId() { return id; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public int getClientId() { return clientId; }
    public double getAmount() { return amount; }
    public String getIssueDate() { return issueDate; }
    public String getStatus() { return status; }
}