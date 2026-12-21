package com.lan.assignment.submission.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "SubmissionFiles")
public class SubmissionFile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "SubmissionFileId")
    private Long submissionFileId;

    @Column(name = "SubmissionId", nullable = false)
    private Long submissionId;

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

    protected SubmissionFile() {
    }

    public SubmissionFile(Long submissionId, String originalName, String storageKey, Long sizeBytes, String sha256) {
        this.submissionId = submissionId;
        this.originalName = originalName;
        this.storageKey = storageKey;
        this.sizeBytes = sizeBytes;
        this.sha256 = sha256;
    }

    public Long getSubmissionFileId() {
        return submissionFileId;
    }

    public void setSubmissionFileId(Long submissionFileId) {
        this.submissionFileId = submissionFileId;
    }

    public Long getSubmissionId() {
        return submissionId;
    }

    public void setSubmissionId(Long submissionId) {
        this.submissionId = submissionId;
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
