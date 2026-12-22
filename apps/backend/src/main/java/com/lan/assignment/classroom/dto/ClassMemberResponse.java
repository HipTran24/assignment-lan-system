package com.lan.assignment.classroom.dto;

import com.lan.assignment.classroom.entity.MemberStatus;
import java.time.Instant;

public record ClassMemberResponse(
        Long studentId, String studentCode, String fullName, String email,
        MemberStatus status, Instant joinedAt, Instant removedAt
) {}
