package com.lan.assignment.assignment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "AssignmentFiles")
public class AssignmentFile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "AssignmentFileId")
    private Long assignmentFileId;

    @Column(name = "AssignmentId", nullable = false)
    private Long assignmentId;

    @Column(name = "OriginalName", length = 255, nullable = false)
    private String originalName;

    @Column(name = "StorageKey", length = 255, nullable = false, unique = true)
    private String storageKey;

    @Column(name = "SizeBytes", nullable = false)
    private Long sizeBytes;

    @Column(name = "Sha256", columnDefinition = "CHAR(64)", length = 64, nullable = false)
    private String sha256;

    @Column(name = "CreatedAt", nullable = false)
    private Instant createdAt = Instant.now();

    protected AssignmentFile() {
    }

    public AssignmentFile(Long assignmentId, String originalName, String storageKey, Long sizeBytes, String sha256) {
        this.assignmentId = assignmentId;
        this.originalName = originalName;
        this.storageKey = storageKey;
        this.sizeBytes = sizeBytes;
        this.sha256 = sha256;
    }

    public Long getAssignmentFileId() {
        return assignmentFileId;
    }

    public void setAssignmentFileId(Long assignmentFileId) {
        this.assignmentFileId = assignmentFileId;
    }

    public Long getAssignmentId() {
        return assignmentId;
    }

    public void setAssignmentId(Long assignmentId) {
        this.assignmentId = assignmentId;
    }

    public String getOriginalName() {
        return originalName;
    }

    public void setOriginalName(String originalName) {
        this.originalName = originalName;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public void setStorageKey(String storageKey) {
        this.storageKey = storageKey;
    }

    public Long getSizeBytes() {
        return sizeBytes;
    }

    public void setSizeBytes(Long sizeBytes) {
        this.sizeBytes = sizeBytes;
    }

    public String getSha256() {
        return sha256;
    }

    public void setSha256(String sha256) {
        this.sha256 = sha256;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
