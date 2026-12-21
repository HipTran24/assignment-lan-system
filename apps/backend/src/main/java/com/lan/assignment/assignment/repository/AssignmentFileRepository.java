package com.lan.assignment.assignment.repository;

import com.lan.assignment.assignment.entity.AssignmentFile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AssignmentFileRepository extends JpaRepository<AssignmentFile, Long> {

    List<AssignmentFile> findByAssignmentIdOrderByCreatedAtAsc(Long assignmentId);
}
