package com.lan.assignment.submission.repository;

import com.lan.assignment.submission.entity.RevisionRequest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RevisionRequestRepository extends JpaRepository<RevisionRequest, Long> {

    List<RevisionRequest> findByAssignmentIdAndStudentIdOrderByDueAtDesc(Long assignmentId, Long studentId);
}
