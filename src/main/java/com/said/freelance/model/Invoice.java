package com.said.freelance.model;

public class Invoice {
    private int id;
    private String invoiceNumber;
    private int clientId;
    private double amount;
    private String status;
    private String dateCreated;
    private String dateDue;
    private String datePaid;
    private String notes;

    public Invoice(int id, String invoiceNumber, int clientId, double amount, String status, String dateCreated, String dateDue, String datePaid, String notes) {
        this.id = id;
        this.invoiceNumber = invoiceNumber;
        this.clientId = clientId;
        this.amount = amount;
        this.status = status;
        this.dateCreated = dateCreated;
        this.dateDue = dateDue;
        this.datePaid = datePaid;
        this.notes = notes;
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public int getClientId() { return clientId; }
    public double getAmount() { return amount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getDateCreated() { return dateCreated; }
    public String getDateDue() { return dateDue; }
    public String getDatePaid() { return datePaid; }
    public String getNotes() { return notes; }
}