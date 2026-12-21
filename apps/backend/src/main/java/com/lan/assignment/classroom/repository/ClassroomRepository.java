package com.lan.assignment.classroom.repository;

import com.lan.assignment.classroom.entity.ClassStatus;
import com.lan.assignment.classroom.entity.Classroom;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ClassroomRepository extends JpaRepository<Classroom, Long> {

    Optional<Classroom> findByJoinCode(String joinCode);

    boolean existsByJoinCode(String joinCode);

    List<Classroom> findByTeacherId(Long teacherId);

    List<Classroom> findByTeacherIdAndStatus(Long teacherId, ClassStatus status);

    List<Classroom> findBySubjectId(Long subjectId);
}
