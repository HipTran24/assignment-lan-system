package com.lan.assignment.classroom;

import com.lan.assignment.audit.service.AuditService;
import com.lan.assignment.auth.security.CurrentUserProvider;
import com.lan.assignment.classroom.dto.ClassSummaryDto;
import com.lan.assignment.classroom.dto.CreateClassRequest;
import com.lan.assignment.classroom.dto.JoinClassRequest;
import com.lan.assignment.classroom.entity.ClassMember;
import com.lan.assignment.classroom.entity.ClassStatus;
import com.lan.assignment.classroom.entity.Classroom;
import com.lan.assignment.classroom.entity.MemberStatus;
import com.lan.assignment.classroom.repository.ClassMemberRepository;
import com.lan.assignment.classroom.repository.ClassroomRepository;
import com.lan.assignment.classroom.service.ClassroomService;
import com.lan.assignment.common.error.ApiException;
import com.lan.assignment.subject.entity.Subject;
import com.lan.assignment.subject.repository.SubjectRepository;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import com.lan.assignment.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ClassroomMembershipServiceTest {

    private ClassroomRepository classroomRepository;
    private ClassMemberRepository classMemberRepository;
    private SubjectRepository subjectRepository;
    private UserRepository userRepository;
    private CurrentUserProvider currentUserProvider;
    private AuditService auditService;
    private ClassroomService classroomService;

    private User teacher;
    private User otherTeacher;
    private User student;
    private Subject subject;
    private Classroom activeClass;
    private Classroom archivedClass;

    @BeforeEach
    void setUp() {
        classroomRepository = mock(ClassroomRepository.class);
        classMemberRepository = mock(ClassMemberRepository.class);
        subjectRepository = mock(SubjectRepository.class);
        userRepository = mock(UserRepository.class);
        currentUserProvider = mock(CurrentUserProvider.class);
        auditService = mock(AuditService.class);

        classroomService = new ClassroomService(
                classroomRepository,
                classMemberRepository,
                subjectRepository,
                userRepository,
                currentUserProvider,
                auditService
        );

        teacher = new User("gv.nguyen", "hash", "ThS. Nguyễn Minh Quang", UserRole.TEACHER, null, "gv@edu.vn");
        teacher.setUserId(2L);

        otherTeacher = new User("gv.other", "hash", "TS. Trần Văn B", UserRole.TEACHER, null, "other@edu.vn");
        otherTeacher.setUserId(99L);

        student = new User("sv220001", "hash", "Trần Thanh Hiệp", UserRole.STUDENT, "220001", "sv@edu.vn");
        student.setUserId(3L);

        subject = new Subject("Lập trình Mạng máy tính");
        subject.setSubjectId(1L);

        activeClass = new Classroom(2L, 1L, "Lập trình Mạng máy tính - N01", "Nhóm 01", "NET2026A");
        activeClass.setClassId(10L);
        activeClass.setStatus(ClassStatus.ACTIVE);

        archivedClass = new Classroom(2L, 1L, "An toàn mạng - K21", null, "SEC2025X");
        archivedClass.setClassId(13L);
        archivedClass.setStatus(ClassStatus.ARCHIVED);

        when(subjectRepository.findById(1L)).thenReturn(Optional.of(subject));
        when(userRepository.findById(2L)).thenReturn(Optional.of(teacher));
        when(classMemberRepository.countByIdClassIdAndStatus(10L, MemberStatus.ACTIVE)).thenReturn(40L);
    }

    @Test
    void joinClass_newStudent_addsActiveMembershipAndReturnsSummary() {
        when(currentUserProvider.getCurrentUser()).thenReturn(student);
        when(classroomRepository.findByJoinCode("NET2026A")).thenReturn(Optional.of(activeClass));
        when(classMemberRepository.findByIdClassIdAndIdStudentId(10L, 3L)).thenReturn(Optional.empty());

        ClassSummaryDto dto = classroomService.joinClass(
                new JoinClassRequest("  net2026a  "),
                new MockHttpServletRequest("POST", "/api/v1/classes/join")
        );

        ArgumentCaptor<ClassMember> captor = ArgumentCaptor.forClass(ClassMember.class);
        verify(classMemberRepository).save(captor.capture());
        assertEquals(MemberStatus.ACTIVE, captor.getValue().getStatus());
        assertNull(captor.getValue().getRemovedAt());
        assertEquals(10L, dto.classId());
        assertEquals("NET2026A", dto.joinCode());
        assertEquals(40L, dto.memberCount());
    }

    @Test
    void joinClass_previouslyRemovedStudent_reactivatesToActiveAndClearsRemovedAt() {
        ClassMember removedMember = new ClassMember(10L, 3L);
        removedMember.setStatus(MemberStatus.REMOVED);
        removedMember.setRemovedAt(Instant.parse("2026-12-20T10:00:00Z"));

        when(currentUserProvider.getCurrentUser()).thenReturn(student);
        when(classroomRepository.findByJoinCode("NET2026A")).thenReturn(Optional.of(activeClass));
        when(classMemberRepository.findByIdClassIdAndIdStudentId(10L, 3L)).thenReturn(Optional.of(removedMember));

        classroomService.joinClass(
                new JoinClassRequest("NET2026A"),
                new MockHttpServletRequest("POST", "/api/v1/classes/join")
        );

        verify(classMemberRepository).save(removedMember);
        assertEquals(MemberStatus.ACTIVE, removedMember.getStatus());
        assertNull(removedMember.getRemovedAt());
    }

    @Test
    void joinClass_archivedClassOrUnknownCodeOrNonStudent_throwsExpectedApiException() {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/classes/join");

        // 1. ARCHIVED class -> 409 CLASS_ARCHIVED
        when(currentUserProvider.getCurrentUser()).thenReturn(student);
        when(classroomRepository.findByJoinCode("SEC2025X")).thenReturn(Optional.of(archivedClass));
        ApiException archivedEx = assertThrows(
                ApiException.class,
                () -> classroomService.joinClass(new JoinClassRequest("SEC2025X"), req)
        );
        assertEquals(HttpStatus.CONFLICT, archivedEx.getStatus());
        assertEquals("CLASS_ARCHIVED", archivedEx.getCode());

        // 2. Unknown code -> 404 CLASS_NOT_FOUND
        when(classroomRepository.findByJoinCode("NOPE9999")).thenReturn(Optional.empty());
        ApiException notFoundEx = assertThrows(
                ApiException.class,
                () -> classroomService.joinClass(new JoinClassRequest("NOPE9999"), req)
        );
        assertEquals(HttpStatus.NOT_FOUND, notFoundEx.getStatus());
        assertEquals("CLASS_NOT_FOUND", notFoundEx.getCode());

        // 3. TEACHER attempting to join -> 403 ACCESS_DENIED
        when(currentUserProvider.getCurrentUser()).thenReturn(teacher);
        ApiException forbiddenEx = assertThrows(
                ApiException.class,
                () -> classroomService.joinClass(new JoinClassRequest("NET2026A"), req)
        );
        assertEquals(HttpStatus.FORBIDDEN, forbiddenEx.getStatus());
        assertEquals("ACCESS_DENIED", forbiddenEx.getCode());
    }

    @Test
    void removeMember_owningTeacher_marksRemovedWithoutDeletingHistory() {
        ClassMember activeMember = new ClassMember(10L, 3L);
        activeMember.setStatus(MemberStatus.ACTIVE);

        when(currentUserProvider.getCurrentUser()).thenReturn(teacher);
        when(classroomRepository.findById(10L)).thenReturn(Optional.of(activeClass));
        when(classMemberRepository.findByIdClassIdAndIdStudentId(10L, 3L)).thenReturn(Optional.of(activeMember));

        classroomService.removeMember(
                10L,
                3L,
                new MockHttpServletRequest("DELETE", "/api/v1/classes/10/members/3")
        );

        verify(classMemberRepository).save(activeMember);
        verify(classMemberRepository, never()).delete(any());
        verify(classMemberRepository, never()).deleteById(any());
        assertEquals(MemberStatus.REMOVED, activeMember.getStatus());
        assertNotNull(activeMember.getRemovedAt());
    }

    @Test
    void removeMember_otherTeacher_throws403AndLogsAccessDenied() {
        when(currentUserProvider.getCurrentUser()).thenReturn(otherTeacher);
        when(classroomRepository.findById(10L)).thenReturn(Optional.of(activeClass));

        MockHttpServletRequest req = new MockHttpServletRequest("DELETE", "/api/v1/classes/10/members/3");
        ApiException ex = assertThrows(
                ApiException.class,
                () -> classroomService.removeMember(10L, 3L, req)
        );

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
        assertEquals("ACCESS_DENIED", ex.getCode());
        verify(auditService).logAccessDenied(eq(99L), eq("CLASS"), eq(10L), eq(req), anyString());
    }

    @Test
    void createClass_teacher_generates8CharJoinCodeAndNormalizesNewSubject() {
        when(currentUserProvider.getCurrentUser()).thenReturn(teacher);
        when(subjectRepository.findBySubjectName("Hệ điều hành")).thenReturn(Optional.empty());
        when(subjectRepository.save(any(Subject.class))).thenAnswer(inv -> {
            Subject s = inv.getArgument(0);
            s.setSubjectId(5L);
            return s;
        });
        when(classroomRepository.existsByJoinCode(anyString())).thenReturn(false);
        when(classroomRepository.save(any(Classroom.class))).thenAnswer(inv -> {
            Classroom c = inv.getArgument(0);
            c.setClassId(25L);
            return c;
        });
        when(classMemberRepository.countByIdClassIdAndStatus(25L, MemberStatus.ACTIVE)).thenReturn(0L);

        ClassSummaryDto dto = classroomService.createClass(
                new CreateClassRequest("  Hệ   điều hành - N02 ", null, "  Hệ   điều   hành ", "Lab 2"),
                new MockHttpServletRequest("POST", "/api/v1/classes")
        );

        assertEquals(25L, dto.classId());
        assertEquals("Hệ điều hành - N02", dto.className());
        assertEquals("Hệ điều hành", dto.subjectName());
        assertEquals(8, dto.joinCode().length());
        assertEquals("ACTIVE", dto.status());
    }

    @Test
    void listClasses_studentSeesOnlyActiveMemberships() {
        ClassMember activeMembership = new ClassMember(10L, 3L);
        when(currentUserProvider.getCurrentUser()).thenReturn(student);
        when(classMemberRepository.findByIdStudentIdAndStatus(3L, MemberStatus.ACTIVE))
                .thenReturn(List.of(activeMembership));
        when(classroomRepository.findAllById(List.of(10L))).thenReturn(List.of(activeClass));
        when(subjectRepository.findAllById(any())).thenReturn(List.of(subject));
        when(userRepository.findAllById(any())).thenReturn(List.of(teacher));

        List<ClassSummaryDto> result = classroomService.listClasses();
        assertEquals(1, result.size());
        assertEquals(10L, result.getFirst().classId());
        assertEquals("Lập trình Mạng máy tính", result.getFirst().subjectName());
    }
}
