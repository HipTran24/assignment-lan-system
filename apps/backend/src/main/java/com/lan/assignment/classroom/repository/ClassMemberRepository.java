package com.lan.assignment.classroom.repository;

import com.lan.assignment.classroom.entity.ClassMember;
import com.lan.assignment.classroom.entity.ClassMemberId;
import com.lan.assignment.classroom.entity.MemberStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ClassMemberRepository extends JpaRepository<ClassMember, ClassMemberId> {

    Optional<ClassMember> findByIdClassIdAndIdStudentId(Long classId, Long studentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT cm FROM ClassMember cm WHERE cm.id.classId = :classId AND cm.id.studentId = :studentId")
    Optional<ClassMember> findForUpdate(@Param("classId") Long classId, @Param("studentId") Long studentId);

    List<ClassMember> findByIdClassIdAndStatus(Long classId, MemberStatus status);

    List<ClassMember> findByIdStudentIdAndStatus(Long studentId, MemberStatus status);

    long countByIdClassIdAndStatus(Long classId, MemberStatus status);
}
