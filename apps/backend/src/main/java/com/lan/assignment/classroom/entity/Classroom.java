package com.lan.assignment.classroom.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(name = "Classes")
public class Classroom {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "ClassId")
    private Long classId;

    @Column(name = "TeacherId", nullable = false)
    private Long teacherId;

    @Column(name = "SubjectId", nullable = false)
    private Long subjectId;

    @Column(name = "ClassName", length = 150, nullable = false)
    private String className;

    @Column(name = "Description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "JoinCode", length = 16, nullable = false, unique = true)
    private String joinCode;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "Status", length = 10, nullable = false)
    private ClassStatus status = ClassStatus.ACTIVE;

    @Column(name = "CreatedAt", nullable = false)
    private Instant createdAt = Instant.now();

    protected Classroom() {
    }

    public Classroom(Long teacherId, Long subjectId, String className, String description, String joinCode) {
        this.teacherId = teacherId;
        this.subjectId = subjectId;
        this.className = className;
        this.description = description;
        this.joinCode = joinCode;
    }

    public Long getClassId() {
        return classId;
    }

    public void setClassId(Long classId) {
        this.classId = classId;
    }

    public Long getTeacherId() {
        return teacherId;
    }

    public void setTeacherId(Long teacherId) {
        this.teacherId = teacherId;
    }

    public Long getSubjectId() {
        return subjectId;
    }

    public void setSubjectId(Long subjectId) {
        this.subjectId = subjectId;
    }

    public String getClassName() {
        return className;
    }

    public void setClassName(String className) {
        this.className = className;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getJoinCode() {
        return joinCode;
    }

    public void setJoinCode(String joinCode) {
        this.joinCode = joinCode;
    }

    public ClassStatus getStatus() {
        return status;
    }

    public void setStatus(ClassStatus status) {
        this.status = status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
