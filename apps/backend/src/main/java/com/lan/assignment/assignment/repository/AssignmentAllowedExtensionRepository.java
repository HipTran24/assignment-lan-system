package com.lan.assignment.assignment.repository;

import com.lan.assignment.assignment.entity.AssignmentAllowedExtension;
import com.lan.assignment.assignment.entity.AssignmentAllowedExtensionId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AssignmentAllowedExtensionRepository
        extends JpaRepository<AssignmentAllowedExtension, AssignmentAllowedExtensionId> {

    List<AssignmentAllowedExtension> findByIdAssignmentId(Long assignmentId);

    void deleteByIdAssignmentId(Long assignmentId);
}
