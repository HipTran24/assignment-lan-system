package com.lan.assignment.classroom.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(name = "ClassMembers")
public class ClassMember {

    @EmbeddedId
    private ClassMemberId id;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "Status", length = 10, nullable = false)
    private MemberStatus status = MemberStatus.ACTIVE;

    @Column(name = "JoinedAt", nullable = false)
    private Instant joinedAt = Instant.now();

    @Column(name = "RemovedAt")
    private Instant removedAt;

    protected ClassMember() {
    }

    public ClassMember(Long classId, Long studentId) {
        this.id = new ClassMemberId(classId, studentId);
    }

    public ClassMemberId getId() {
        return id;
    }

    public void setId(ClassMemberId id) {
        this.id = id;
    }

    public MemberStatus getStatus() {
        return status;
    }

    public void setStatus(MemberStatus status) {
        this.status = status;
    }

    public Instant getJoinedAt() {
        return joinedAt;
    }

    public void setJoinedAt(Instant joinedAt) {
        this.joinedAt = joinedAt;
    }

    public Instant getRemovedAt() {
        return removedAt;
    }

    public void setRemovedAt(Instant removedAt) {
        this.removedAt = removedAt;
    }
}
