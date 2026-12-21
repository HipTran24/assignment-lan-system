package com.lan.assignment.submission.repository;

import com.lan.assignment.submission.entity.SubmissionFile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SubmissionFileRepository extends JpaRepository<SubmissionFile, Long> {

    List<SubmissionFile> findBySubmissionIdOrderByCreatedAtAsc(Long submissionId);

    List<SubmissionFile> findBySubmissionIdIn(List<Long> submissionIds);
}
