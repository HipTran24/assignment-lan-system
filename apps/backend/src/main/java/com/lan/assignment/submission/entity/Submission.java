package com.lan.assignment.submission.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "Submissions")
public class Submission {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "SubmissionId")
    private Long submissionId;

    @Column(name = "AssignmentId", nullable = false)
    private Long assignmentId;

    @Column(name = "StudentId", nullable = false)
    private Long studentId;

    @Column(name = "AttemptNo", nullable = false)
    private Integer attemptNo;

    @Column(name = "ClientRequestId", columnDefinition = "CHAR(36)", length = 36, nullable = false)
    private String clientRequestId;

    @Column(name = "SubmittedAt", nullable = false)
    private Instant submittedAt = Instant.now();

    @Column(name = "DueAtSnapshot", nullable = false)
    private Instant dueAtSnapshot;

    @Column(name = "RevisionRequestId", unique = true)
    private Long revisionRequestId;

    protected Submission() {
    }

    public Submission(
            Long assignmentId,
            Long studentId,
            Integer attemptNo,
            String clientRequestId,
            Instant dueAtSnapshot,
            Long revisionRequestId
    ) {
        this.assignmentId = assignmentId;
        this.studentId = studentId;
        this.attemptNo = attemptNo;
        this.clientRequestId = clientRequestId;
        this.dueAtSnapshot = dueAtSnapshot;
        this.revisionRequestId = revisionRequestId;
    }

    public Long getSubmissionId() {
        return submissionId;
    }

    public void setSubmissionId(Long submissionId) {
        this.submissionId = submissionId;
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

    public Integer getAttemptNo() {
        return attemptNo;
    }

    public void setAttemptNo(Integer attemptNo) {
        this.attemptNo = attemptNo;
    }

    public String getClientRequestId() {
        return clientRequestId;
    }

    public void setClientRequestId(String clientRequestId) {
        this.clientRequestId = clientRequestId;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(Instant submittedAt) {
        this.submittedAt = submittedAt;
    }

    public Instant getDueAtSnapshot() {
        return dueAtSnapshot;
    }

    public void setDueAtSnapshot(Instant dueAtSnapshot) {
        this.dueAtSnapshot = dueAtSnapshot;
    }

    public Long getRevisionRequestId() {
        return revisionRequestId;
    }

    public void setRevisionRequestId(Long revisionRequestId) {
        this.revisionRequestId = revisionRequestId;
    }
}
