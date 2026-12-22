package com.lan.assignment.subject.dto;

import com.lan.assignment.subject.entity.Subject;

public record SubjectDto(
        Long subjectId,
        String subjectName
) {
    public static SubjectDto from(Subject subject) {
        return new SubjectDto(subject.getSubjectId(), subject.getSubjectName());
    }
}
