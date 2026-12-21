package com.lan.assignment.grading.repository;

import com.lan.assignment.grading.entity.Grade;
import com.lan.assignment.grading.entity.GradeStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GradeRepository extends JpaRepository<Grade, Long> {

    Optional<Grade> findBySubmissionId(Long submissionId);

    List<Grade> findBySubmissionIdIn(List<Long> submissionIds);

    Optional<Grade> findBySubmissionIdAndStatus(Long submissionId, GradeStatus status);
}
