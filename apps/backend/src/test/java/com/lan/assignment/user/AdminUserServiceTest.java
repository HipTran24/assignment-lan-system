package com.lan.assignment.user;

import com.lan.assignment.audit.service.AuditService;
import com.lan.assignment.auth.security.CurrentUserProvider;
import com.lan.assignment.auth.security.SessionInvalidationService;
import com.lan.assignment.classroom.entity.ClassMember;
import com.lan.assignment.classroom.entity.Classroom;
import com.lan.assignment.classroom.repository.ClassMemberRepository;
import com.lan.assignment.classroom.repository.ClassroomRepository;
import com.lan.assignment.common.error.ApiException;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import com.lan.assignment.user.repository.UserRepository;
import com.lan.assignment.user.service.AdminUserService;
import com.lan.assignment.user.service.AdminUserService.AdminResetPasswordRequest;
import com.lan.assignment.user.service.AdminUserService.BulkImportStudentsRequest;
import com.lan.assignment.user.service.AdminUserService.CreateUserRequest;
import com.lan.assignment.user.service.AdminUserService.ParsedStudentRow;
import com.lan.assignment.user.service.AdminUserService.UpdateUserStatusRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminUserServiceTest {

    private UserRepository userRepository;
    private ClassroomRepository classroomRepository;
    private ClassMemberRepository classMemberRepository;
    private PasswordEncoder passwordEncoder;
    private CurrentUserProvider currentUserProvider;
    private SessionInvalidationService sessionInvalidationService;
    private AuditService auditService;
    private AdminUserService adminUserService;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        classroomRepository = mock(ClassroomRepository.class);
        classMemberRepository = mock(ClassMemberRepository.class);
        passwordEncoder = new BCryptPasswordEncoder(4);
        currentUserProvider = mock(CurrentUserProvider.class);
        sessionInvalidationService = mock(SessionInvalidationService.class);
        auditService = mock(AuditService.class);

        User admin = new User("admin", "hash", "Quản trị hệ thống", UserRole.ADMIN, null, null);
        admin.setUserId(1L);
        when(currentUserProvider.getCurrentUser()).thenReturn(admin);

        adminUserService = new AdminUserService(
                userRepository,
                classroomRepository,
                classMemberRepository,
                passwordEncoder,
                currentUserProvider,
                sessionInvalidationService,
                auditService
        );
    }

    @Test
    void parseSingleStudentLineShouldSupportExcelTsvCsvAndRowIndex() {
        Optional<ParsedStudentRow> tsv3Cols =
                AdminUserService.parseSingleStudentLine("2380600016\tNguyễn Tấn\tAn");
        assertThat(tsv3Cols).isPresent();
        assertThat(tsv3Cols.get().studentCode()).isEqualTo("2380600016");
        assertThat(tsv3Cols.get().fullName()).isEqualTo("Nguyễn Tấn An");

        Optional<ParsedStudentRow> withSttAndEmail =
                AdminUserService.parseSingleStudentLine("09\t2380600636\tTrần Thanh\tHiệp\thiep@example.edu.vn");
        assertThat(withSttAndEmail).isPresent();
        assertThat(withSttAndEmail.get().studentCode()).isEqualTo("2380600636");
        assertThat(withSttAndEmail.get().fullName()).isEqualTo("Trần Thanh Hiệp");
        assertThat(withSttAndEmail.get().email()).isEqualTo("hiep@example.edu.vn");

        Optional<ParsedStudentRow> csvQuoted =
                AdminUserService.parseSingleStudentLine("\"2380602211\",\"Dương Thị Kiều Tiên\"");
        assertThat(csvQuoted).isPresent();
        assertThat(csvQuoted.get().studentCode()).isEqualTo("2380602211");
        assertThat(csvQuoted.get().fullName()).isEqualTo("Dương Thị Kiều Tiên");
    }

    @Test
    void createTeacherAndStudentShouldUseExpectedDefaultPasswords() {
        AtomicLong seq = new AtomicLong(100L);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setUserId(seq.incrementAndGet());
            return u;
        });

        var teacherRes = adminUserService.createUser(
                new CreateUserRequest("TEACHER", "TS. Lê Minh Hoàng", "gv.hoang", null, "hoang@edu.vn", "", null),
                null
        );
        assertThat(teacherRes.user().role()).isEqualTo("TEACHER");
        assertThat(teacherRes.user().username()).isEqualTo("gv.hoang");
        assertThat(teacherRes.user().studentCode()).isNull();
        assertThat(teacherRes.initialPassword()).isEqualTo("Demo@123");

        var studentRes = adminUserService.createUser(
                new CreateUserRequest("STUDENT", "Nguyễn Văn Mới", "", "2380699999", null, "", null),
                null
        );
        assertThat(studentRes.user().role()).isEqualTo("STUDENT");
        assertThat(studentRes.user().username()).isEqualTo("2380699999");
        assertThat(studentRes.user().studentCode()).isEqualTo("2380699999");
        assertThat(studentRes.initialPassword()).isEqualTo("2380699999");
    }

    @Test
    void bulkImportShouldSkipHeaderDeduplicateHashPasswordsAndOptionallyEnrollClass() {
        User existingStudent = new User("2380600016", "hash", "Nguyễn Tấn An", UserRole.STUDENT, "2380600016", null);
        existingStudent.setUserId(3L);
        when(userRepository.findAll()).thenReturn(List.of(existingStudent));

        Classroom classroom = new Classroom(2L, 1L, "Lập trình mạng máy tính - N02", "", "NET2026B");
        classroom.setClassId(5L);
        when(classroomRepository.findById(5L)).thenReturn(Optional.of(classroom));
        when(classMemberRepository.findByIdClassIdAndIdStudentId(any(), any())).thenReturn(Optional.empty());
        when(classMemberRepository.save(any(ClassMember.class))).thenAnswer(inv -> inv.getArgument(0));

        AtomicLong seq = new AtomicLong(50L);
        when(userRepository.saveAll(any())).thenAnswer(inv -> {
            List<User> list = inv.getArgument(0);
            list.forEach(u -> u.setUserId(seq.incrementAndGet()));
            return list;
        });

        String pasted = """
                STT\tMSSV\tHọ đệm\tTên
                1\t2380600016\tNguyễn Tấn\tAn
                2\t2380690001\tPhạm Minh\tKhang
                3\t2380690002\tLê Bảo\tChâu
                3\t2380690002\tLê Bảo\tChâu
                """;

        var result = adminUserService.importStudents(new BulkImportStudentsRequest(pasted, 5L), null);
        assertThat(result.totalParsed()).isEqualTo(3);
        assertThat(result.createdCount()).isEqualTo(2);
        assertThat(result.existingCount()).isEqualTo(1);
        assertThat(result.enrolledToClassCount()).isEqualTo(3);
        assertThat(result.invalidLines()).isEmpty();
    }

    @Test
    void lockUnlockAndResetPasswordShouldProtectSelfAndInvalidateSessions() {
        User adminSelf = currentUserProvider.getCurrentUser();
        when(userRepository.findById(1L)).thenReturn(Optional.of(adminSelf));

        assertThatThrownBy(() ->
                adminUserService.updateUserStatus(1L, new UpdateUserStatusRequest(false), null)
        ).isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        User student = new User("2380600636", "oldHash", "Trần Thanh Hiệp", UserRole.STUDENT, "2380600636", null);
        student.setUserId(11L);
        when(userRepository.findById(11L)).thenReturn(Optional.of(student));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        var locked = adminUserService.updateUserStatus(11L, new UpdateUserStatusRequest(false), null);
        assertThat(locked.locked()).isTrue();
        verify(sessionInvalidationService).invalidateAllUserSessions(11L);

        var reset = adminUserService.resetPassword(11L, new AdminResetPasswordRequest(""), null);
        assertThat(reset.newPassword()).isEqualTo("2380600636");
        assertThat(passwordEncoder.matches("2380600636", student.getPasswordHash())).isTrue();
    }
}
