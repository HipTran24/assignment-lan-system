package com.lan.assignment.classroom.service;

import com.lan.assignment.auth.security.CurrentUserProvider;
import com.lan.assignment.classroom.dto.ClassMemberResponse;
import com.lan.assignment.classroom.entity.ClassMember;
import com.lan.assignment.classroom.entity.MemberStatus;
import com.lan.assignment.classroom.repository.ClassMemberRepository;
import com.lan.assignment.classroom.repository.ClassroomRepository;
import com.lan.assignment.common.error.ApiException;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import com.lan.assignment.user.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ClassMemberQueryService {
    private final CurrentUserProvider currentUser;
    private final ClassroomRepository classrooms;
    private final ClassMemberRepository members;
    private final UserRepository users;

    public ClassMemberQueryService(CurrentUserProvider currentUser, ClassroomRepository classrooms,
                                   ClassMemberRepository members, UserRepository users) {
        this.currentUser = currentUser;
        this.classrooms = classrooms;
        this.members = members;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<ClassMemberResponse> list(Long classId) {
        User actor = currentUser.getCurrentUser();
        boolean admin = actor.getRole() == UserRole.ADMIN;
        if (!admin && actor.getRole() != UserRole.TEACHER) throw forbidden();
        var course = classrooms.findById(classId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "CLASS_NOT_FOUND", "Không tìm thấy lớp học."));
        if (!admin && !course.getTeacherId().equals(actor.getUserId())) throw forbidden();

        // Both filters need the roster, including students with retained submission history.
        List<ClassMember> roster = new ArrayList<>(members.findByIdClassIdAndStatus(classId, MemberStatus.ACTIVE));
        roster.addAll(members.findByIdClassIdAndStatus(classId, MemberStatus.REMOVED));
        if (roster.isEmpty()) return List.of();
        var ids = roster.stream().map(m -> m.getId().getStudentId()).toList();
        var students = users.findAllById(ids).stream().collect(Collectors.toMap(User::getUserId, Function.identity()));
        return roster.stream().map(m -> {
            User student = students.get(m.getId().getStudentId());
            return new ClassMemberResponse(student.getUserId(), student.getStudentCode(), student.getFullName(),
                    student.getEmail(), m.getStatus(), m.getJoinedAt(), m.getRemovedAt());
        }).sorted(Comparator.comparing(ClassMemberResponse::studentId)).toList();
    }

    private ApiException forbidden() {
        return new ApiException(HttpStatus.FORBIDDEN, "CLASS_FORBIDDEN", "Bạn không có quyền xem thành viên lớp này.");
    }
}
