package com.lan.assignment.classroom;

import com.lan.assignment.auth.security.CurrentUserProvider;
import com.lan.assignment.classroom.controller.ClassMemberQueryController;
import com.lan.assignment.classroom.entity.ClassMember;
import com.lan.assignment.classroom.entity.Classroom;
import com.lan.assignment.classroom.entity.MemberStatus;
import com.lan.assignment.classroom.repository.ClassMemberRepository;
import com.lan.assignment.classroom.repository.ClassroomRepository;
import com.lan.assignment.classroom.service.ClassMemberQueryService;
import com.lan.assignment.common.error.ApiException;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import com.lan.assignment.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ClassMemberQueryServiceTest {
    private final CurrentUserProvider session = mock(CurrentUserProvider.class);
    private final ClassroomRepository classes = mock(ClassroomRepository.class);
    private final ClassMemberRepository members = mock(ClassMemberRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final ClassMemberQueryController controller = new ClassMemberQueryController(
            new ClassMemberQueryService(session, classes, members, users));

    private User user(long id, UserRole role) {
        User u = new User("u" + id, "unused", "Student " + id, role, "SV" + id, null);
        u.setUserId(id);
        return u;
    }

    private void classroom() {
        when(classes.findById(1L)).thenReturn(Optional.of(new Classroom(2L, 1L, "LAN", "", "LAN123")));
    }

    @Test void ownerSeesActiveAndRemovedInStableOrder() {
        classroom();
        when(session.getCurrentUser()).thenReturn(user(2, UserRole.TEACHER));
        var removed = new ClassMember(1L, 3L);
        removed.setStatus(MemberStatus.REMOVED);
        when(members.findByIdClassIdAndStatus(1L, MemberStatus.ACTIVE)).thenReturn(List.of(new ClassMember(1L, 4L)));
        when(members.findByIdClassIdAndStatus(1L, MemberStatus.REMOVED)).thenReturn(List.of(removed));
        when(users.findAllById(List.of(4L, 3L))).thenReturn(List.of(user(3, UserRole.STUDENT), user(4, UserRole.STUDENT)));
        var result = controller.members(1L);
        assertEquals(2, result.size());
        assertEquals("SV3", result.getFirst().studentCode());
        assertEquals(MemberStatus.REMOVED, result.getFirst().status());
        assertEquals(MemberStatus.ACTIVE, result.getLast().status());
    }

    @Test void adminCanReadEmptyClass() {
        classroom();
        when(session.getCurrentUser()).thenReturn(user(1, UserRole.ADMIN));
        assertTrue(controller.members(1L).isEmpty());
        verifyNoInteractions(users);
    }

    @Test void studentCannotReadEvenWithMatchingId() {
        when(session.getCurrentUser()).thenReturn(user(2, UserRole.STUDENT));
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ApiException.class, () -> controller.members(1L)).getStatus());
        verifyNoInteractions(classes, members, users);
    }

    @Test void otherTeacherIsDeniedBeforeRosterQuery() {
        classroom();
        when(session.getCurrentUser()).thenReturn(user(9, UserRole.TEACHER));
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ApiException.class, () -> controller.members(1L)).getStatus());
        verifyNoInteractions(members, users);
    }

    @Test void missingClassIsNotAnEmptyRoster() {
        when(session.getCurrentUser()).thenReturn(user(2, UserRole.TEACHER));
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ApiException.class, () -> controller.members(1L)).getStatus());
    }

    @Test void requiresSession() {
        when(session.getCurrentUser()).thenThrow(new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Login"));
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ApiException.class, () -> controller.members(1L)).getStatus());
        verifyNoInteractions(classes, members, users);
    }
}
