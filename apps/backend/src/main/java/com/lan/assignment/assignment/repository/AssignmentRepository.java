package com.lan.assignment.assignment.repository;

import com.lan.assignment.assignment.entity.Assignment;
import com.lan.assignment.assignment.entity.AssignmentStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AssignmentRepository extends JpaRepository<Assignment, Long> {

    List<Assignment> findByClassIdOrderByDueAtDesc(Long classId);

    List<Assignment> findByClassIdAndStatusOrderByDueAtDesc(Long classId, AssignmentStatus status);
}
