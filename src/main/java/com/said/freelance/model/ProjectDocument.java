package com.said.freelance.model;

public class ProjectDocument {
    private int id;
    private Integer projectId;
    private Integer clientId;
    private String fileName;
    private String filePath;
    private String fileType;
    private String category;
    private String status;
    private String createdAt;

    // Convenience field populated by the DAO join - not a DB column.
    private String projectName;

    public ProjectDocument(int id, Integer projectId, Integer clientId, String fileName,
                            String filePath, String fileType, String category,
                            String status, String createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.clientId = clientId;
        this.fileName = fileName;
        this.filePath = filePath;
        this.fileType = fileType;
        this.category = category;
        this.status = status;
        this.createdAt = createdAt;
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }

    public Integer getProjectId() { return projectId; }
    public void setProjectId(Integer projectId) { this.projectId = projectId; }

    public Integer getClientId() { return clientId; }
    public void setClientId(Integer clientId) { this.clientId = clientId; }

    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }

    public String getFilePath() { return filePath; }
    public void setFilePath(String filePath) { this.filePath = filePath; }

    public String getFileType() { return fileType; }
    public void setFileType(String fileType) { this.fileType = fileType; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getProjectName() { return projectName; }
    public void setProjectName(String projectName) { this.projectName = projectName; }

    /** Label shown in the notification list, e.g. "invoice_march.pdf — Bright Loop". */
    public String getDisplayLabel() {
        String projectPart = (projectName != null && !projectName.isBlank()) ? projectName : "Unassigned";
        return fileName + "  —  " + projectPart;
    }

    @Override
    public String toString() {
        return fileName;
    }
}
