package com.lan.assignment.subject.repository;

import com.lan.assignment.subject.entity.Subject;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SubjectRepository extends JpaRepository<Subject, Long> {

    Optional<Subject> findBySubjectName(String subjectName);

    List<Subject> findAllByOrderBySubjectNameAsc();
}
