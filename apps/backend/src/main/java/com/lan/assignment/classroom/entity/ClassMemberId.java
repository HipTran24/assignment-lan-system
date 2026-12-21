package com.lan.assignment.classroom.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.Objects;

@Embeddable
public class ClassMemberId implements Serializable {

    @Column(name = "ClassId", nullable = false)
    private Long classId;

    @Column(name = "StudentId", nullable = false)
    private Long studentId;

    protected ClassMemberId() {
    }

    public ClassMemberId(Long classId, Long studentId) {
        this.classId = classId;
        this.studentId = studentId;
    }

    public Long getClassId() {
        return classId;
    }

    public void setClassId(Long classId) {
        this.classId = classId;
    }

    public Long getStudentId() {
        return studentId;
    }

    public void setStudentId(Long studentId) {
        this.studentId = studentId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ClassMemberId that)) return false;
        return Objects.equals(classId, that.classId) && Objects.equals(studentId, that.studentId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(classId, studentId);
    }
}
