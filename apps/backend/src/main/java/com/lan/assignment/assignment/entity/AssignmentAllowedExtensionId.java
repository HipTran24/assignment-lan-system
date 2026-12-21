package com.lan.assignment.assignment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.Objects;

@Embeddable
public class AssignmentAllowedExtensionId implements Serializable {

    @Column(name = "AssignmentId", nullable = false)
    private Long assignmentId;

    @Column(name = "Extension", length = 20, nullable = false)
    private String extension;

    protected AssignmentAllowedExtensionId() {
    }

    public AssignmentAllowedExtensionId(Long assignmentId, String extension) {
        this.assignmentId = assignmentId;
        this.extension = extension;
    }

    public Long getAssignmentId() {
        return assignmentId;
    }

    public void setAssignmentId(Long assignmentId) {
        this.assignmentId = assignmentId;
    }

    public String getExtension() {
        return extension;
    }

    public void setExtension(String extension) {
        this.extension = extension;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AssignmentAllowedExtensionId that)) return false;
        return Objects.equals(assignmentId, that.assignmentId) && Objects.equals(extension, that.extension);
    }

    @Override
    public int hashCode() {
        return Objects.hash(assignmentId, extension);
    }
}
