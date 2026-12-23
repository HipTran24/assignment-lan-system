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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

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

    @Test
    void importStudentsFromXlsxFileShouldExtractColumnsFromMultiColumnWorkbook() throws Exception {
        when(userRepository.findAll()).thenReturn(List.of());
        AtomicLong seq = new AtomicLong(200L);
        when(userRepository.saveAll(any())).thenAnswer(inv -> {
            List<User> list = inv.getArgument(0);
            list.forEach(u -> u.setUserId(seq.incrementAndGet()));
            return list;
        });

        byte[] xlsxBytes = buildSampleUniversityXlsx();
        MockMultipartFile xlsxFile = new MockMultipartFile(
                "file",
                "danh-sach-lop-23dthd.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                xlsxBytes
        );

        var res = adminUserService.importStudentsFromFile(xlsxFile, null, null);
        assertThat(res.totalParsed()).isEqualTo(2);
        assertThat(res.createdCount()).isEqualTo(2);
        assertThat(res.invalidLines()).isEmpty();
        assertThat(res.createdStudents()).hasSize(2);
        assertThat(res.createdStudents().get(0).username()).isEqualTo("2380600636");
        assertThat(res.createdStudents().get(0).fullName()).isEqualTo("Trần Thanh Hiệp");
        assertThat(res.createdStudents().get(0).email()).isEqualTo("hiep@example.edu.vn");
        assertThat(res.createdStudents().get(1).username()).isEqualTo("2380600016");
        assertThat(res.createdStudents().get(1).fullName()).isEqualTo("Nguyễn Tấn An");
    }

    private static byte[] buildSampleUniversityXlsx() throws Exception {
        String workbookXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                          xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <sheets>
                    <sheet name="DanhSachSV" sheetId="1" r:id="rId1"/>
                  </sheets>
                </workbook>
                """;
        String relsXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                </Relationships>
                """;
        String sharedStringsXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="12" uniqueCount="12">
                  <si><t>DANH SÁCH SINH VIÊN LỚP HỌC PHẦN</t></si>
                  <si><t>STT</t></si>
                  <si><t>Mã SV</t></si>
                  <si><t>Họ đệm</t></si>
                  <si><t>Tên</t></si>
                  <si><t>Lớp</t></si>
                  <si><t>Ngày sinh</t></si>
                  <si><t>Email</t></si>
                  <si><t>Trần Thanh</t></si>
                  <si><t>Hiệp</t></si>
                  <si><t>23DTHD5</t></si>
                  <si><t>15/05/2005</t></si>
                </sst>
                """;
        String sheet1Xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <sheetData>
                    <row r="1"><c r="A1" t="s"><v>0</v></c></row>
                    <row r="3">
                      <c r="A3" t="s"><v>1</v></c>
                      <c r="B3" t="s"><v>2</v></c>
                      <c r="C3" t="s"><v>3</v></c>
                      <c r="D3" t="s"><v>4</v></c>
                      <c r="E3" t="s"><v>5</v></c>
                      <c r="F3" t="s"><v>6</v></c>
                      <c r="G3" t="s"><v>7</v></c>
                    </row>
                    <row r="4">
                      <c r="A4"><v>1</v></c>
                      <c r="B4"><v>2.380600636E9</v></c>
                      <c r="C4" t="s"><v>8</v></c>
                      <c r="D4" t="s"><v>9</v></c>
                      <c r="E4" t="s"><v>10</v></c>
                      <c r="F4" t="s"><v>11</v></c>
                      <c r="G4" t="inlineStr"><is><t>hiep@example.edu.vn</t></is></c>
                    </row>
                    <row r="5">
                      <c r="A5"><v>2</v></c>
                      <c r="B5"><v>2380600016</v></c>
                      <c r="C5" t="inlineStr"><is><t>Nguyễn Tấn</t></is></c>
                      <c r="D5" t="inlineStr"><is><t>An</t></is></c>
                      <c r="E5" t="s"><v>10</v></c>
                    </row>
                  </sheetData>
                </worksheet>
                """;

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos, StandardCharsets.UTF_8)) {
            putEntry(zos, "xl/workbook.xml", workbookXml);
            putEntry(zos, "xl/_rels/workbook.xml.rels", relsXml);
            putEntry(zos, "xl/sharedStrings.xml", sharedStringsXml);
            putEntry(zos, "xl/worksheets/sheet1.xml", sheet1Xml);
        }
        return bos.toByteArray();
    }

    private static void putEntry(ZipOutputStream zos, String name, String xml) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(xml.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }
}
