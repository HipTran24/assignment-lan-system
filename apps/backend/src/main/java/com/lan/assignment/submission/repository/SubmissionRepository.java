package com.lan.assignment.submission.repository;

import com.lan.assignment.submission.entity.Submission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SubmissionRepository extends JpaRepository<Submission, Long> {

    Optional<Submission> findByStudentIdAndClientRequestId(Long studentId, String clientRequestId);

    List<Submission> findByAssignmentIdAndStudentIdOrderByAttemptNoDesc(Long assignmentId, Long studentId);

    List<Submission> findByAssignmentIdOrderByStudentIdAscAttemptNoDesc(Long assignmentId);

    boolean existsByAssignmentId(Long assignmentId);

    @Query("SELECT COALESCE(MAX(s.attemptNo), 0) FROM Submission s WHERE s.assignmentId = :assignmentId AND s.studentId = :studentId")
    int findMaxAttemptNo(@Param("assignmentId") Long assignmentId, @Param("studentId") Long studentId);
}
