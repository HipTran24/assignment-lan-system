package com.lan.assignment.assignment.entity;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "AssignmentAllowedExtensions")
public class AssignmentAllowedExtension {

    @EmbeddedId
    private AssignmentAllowedExtensionId id;

    protected AssignmentAllowedExtension() {
    }

    public AssignmentAllowedExtension(Long assignmentId, String extension) {
        this.id = new AssignmentAllowedExtensionId(assignmentId, extension);
    }

    public AssignmentAllowedExtensionId getId() {
        return id;
    }

    public void setId(AssignmentAllowedExtensionId id) {
        this.id = id;
    }
}
