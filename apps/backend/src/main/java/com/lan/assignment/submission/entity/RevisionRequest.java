package com.lan.assignment.submission.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "RevisionRequests")
public class RevisionRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "RevisionRequestId")
    private Long revisionRequestId;

    @Column(name = "AssignmentId", nullable = false)
    private Long assignmentId;

    @Column(name = "StudentId", nullable = false)
    private Long studentId;

    @Column(name = "SourceSubmissionId")
    private Long sourceSubmissionId;

    @Column(name = "DueAt", nullable = false)
    private Instant dueAt;

    @Column(name = "Reason", columnDefinition = "TEXT")
    private String reason;

    @Column(name = "RequestedAt", nullable = false)
    private Instant requestedAt = Instant.now();

    protected RevisionRequest() {
    }

    public RevisionRequest(Long assignmentId, Long studentId, Long sourceSubmissionId, Instant dueAt, String reason) {
        this.assignmentId = assignmentId;
        this.studentId = studentId;
        this.sourceSubmissionId = sourceSubmissionId;
        this.dueAt = dueAt;
        this.reason = reason;
    }

    public Long getRevisionRequestId() {
        return revisionRequestId;
    }

    public void setRevisionRequestId(Long revisionRequestId) {
        this.revisionRequestId = revisionRequestId;
    }

    public Long getAssignmentId() {
        return assignmentId;
    }

    public void setAssignmentId(Long assignmentId) {
        this.assignmentId = assignmentId;
    }

    public Long getStudentId() {
        return studentId;
    }

    public void setStudentId(Long studentId) {
        this.studentId = studentId;
    }

    public Long getSourceSubmissionId() {
        return sourceSubmissionId;
    }

    public void setSourceSubmissionId(Long sourceSubmissionId) {
        this.sourceSubmissionId = sourceSubmissionId;
    }

    public Instant getDueAt() {
        return dueAt;
    }

    public void setDueAt(Instant dueAt) {
        this.dueAt = dueAt;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Instant getRequestedAt() {
        return requestedAt;
    }

    public void setRequestedAt(Instant requestedAt) {
        this.requestedAt = requestedAt;
    }
}
