package com.lan.assignment.grading;

import com.lan.assignment.assignment.entity.Assignment;
import com.lan.assignment.assignment.entity.AssignmentStatus;
import com.lan.assignment.assignment.repository.AssignmentRepository;
import com.lan.assignment.audit.entity.AuditLog;
import com.lan.assignment.audit.repository.AuditLogRepository;
import com.lan.assignment.audit.service.AuditService;
import com.lan.assignment.auth.security.AuthenticatedUser;
import com.lan.assignment.auth.security.CurrentUserProvider;
import com.lan.assignment.auth.security.SessionInvalidationService;
import com.lan.assignment.classroom.entity.ClassMember;
import com.lan.assignment.classroom.entity.Classroom;
import com.lan.assignment.classroom.entity.MemberStatus;
import com.lan.assignment.classroom.repository.ClassMemberRepository;
import com.lan.assignment.classroom.repository.ClassroomRepository;
import com.lan.assignment.common.config.AppProperties;
import com.lan.assignment.common.error.GlobalExceptionHandler;
import com.lan.assignment.common.storage.StorageService;
import com.lan.assignment.grading.controller.GradingController;
import com.lan.assignment.grading.entity.Grade;
import com.lan.assignment.grading.entity.GradeStatus;
import com.lan.assignment.grading.repository.GradeRepository;
import com.lan.assignment.grading.service.AssignmentExportService;
import com.lan.assignment.grading.service.GradingService;
import com.lan.assignment.submission.entity.Submission;
import com.lan.assignment.submission.entity.SubmissionFile;
import com.lan.assignment.submission.repository.SubmissionFileRepository;
import com.lan.assignment.submission.repository.SubmissionRepository;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import com.lan.assignment.user.repository.UserRepository;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Unit & MockMvc tests cho H2-3 (GradingService, AssignmentExportService, GradingController):
 * - TC10: Cham nhap DRAFT -> cong bo PUBLISHED, kiem tra quyen so huu lop (403 FORBIDDEN + AuditLog ACCESS_DENIED).
 * - TC11: Xuat CSV UTF-8 BOM (EF BB BF), tieng Viet co dau, chong Formula Injection (=, +, -, @, \t, \r),
 *         va LatestPublishedScore khi AttemptNo = 2 chua cham / nhap.
 * - TC11 & TC16: Xuat ZIP theo luong khong set Content-Length (phuc vu Transfer-Encoding: chunked),
 *         Deflater.BEST_SPEED, dat ten {StudentCode}_{FullNameNoSign}/{SanitizedName} va khong ghi de tep trung ten.
 */
class GradingAndExportTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-21T10:00:00Z");
    private static final Instant DUE_AT = Instant.parse("2026-12-22T12:00:00Z");

    @TempDir
    Path tempDir;

    private UserRepository userRepository;
    private ClassroomRepository classroomRepository;
    private ClassMemberRepository classMemberRepository;
    private AssignmentRepository assignmentRepository;
    private SubmissionRepository submissionRepository;
    private SubmissionFileRepository submissionFileRepository;
    private GradeRepository gradeRepository;
    private AuditLogRepository auditLogRepository;

    private StorageService storageService;
    private MockMvc mockMvc;

    private final Map<Long, User> usersById = new LinkedHashMap<>();
    private final Map<Long, Classroom> classroomsById = new LinkedHashMap<>();
    private final List<ClassMember> classMembers = new ArrayList<>();
    private final Map<Long, Assignment> assignmentsById = new LinkedHashMap<>();
    private final Map<Long, Submission> submissionsById = new LinkedHashMap<>();
    private final List<SubmissionFile> submissionFiles = new ArrayList<>();
    private final Map<Long, Grade> gradesBySubmissionId = new LinkedHashMap<>();
    private final List<AuditLog> recordedAuditLogs = new ArrayList<>();
    private final AtomicLong gradeIdSequence = new AtomicLong(500L);
    private final AtomicInteger recordedZipLevel = new AtomicInteger(-99);

    private User ownerTeacher;
    private User otherTeacher;
    private User studentHiep;
    private Classroom classroom;
    private Assignment assignment;

    @BeforeEach
    void setUp() throws IOException {
        userRepository = Mockito.mock(UserRepository.class);
        classroomRepository = Mockito.mock(ClassroomRepository.class);
        classMemberRepository = Mockito.mock(ClassMemberRepository.class);
        assignmentRepository = Mockito.mock(AssignmentRepository.class);
        submissionRepository = Mockito.mock(SubmissionRepository.class);
        submissionFileRepository = Mockito.mock(SubmissionFileRepository.class);
        gradeRepository = Mockito.mock(GradeRepository.class);
        auditLogRepository = Mockito.mock(AuditLogRepository.class);

        usersById.clear();
        classroomsById.clear();
        classMembers.clear();
        assignmentsById.clear();
        submissionsById.clear();
        submissionFiles.clear();
        gradesBySubmissionId.clear();
        recordedAuditLogs.clear();
        gradeIdSequence.set(500L);
        recordedZipLevel.set(-99);

        stubRepositories();

        AppProperties appProperties = new AppProperties(
                new AppProperties.Discovery(false, 0, "127.0.0.1", "DISCOVER_ASSIGNMENT_LAN"),
                new AppProperties.Storage(
                        tempDir.toString(),
                        1024L,
                        5,
                        52_428_800L,
                        List.of("pdf", "docx", "txt", "java", "zip")
                )
        );
        storageService = new StorageService(appProperties);

        CurrentUserProvider currentUserProvider =
                new CurrentUserProvider(userRepository, new SessionInvalidationService());
        AuditService auditService = new AuditService(auditLogRepository);
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

        GradingService gradingService = new GradingService(
                submissionRepository,
                assignmentRepository,
                classroomRepository,
                gradeRepository,
                currentUserProvider,
                auditService,
                fixedClock
        );

        AssignmentExportService exportService = new AssignmentExportService(
                assignmentRepository,
                classroomRepository,
                classMemberRepository,
                userRepository,
                submissionRepository,
                submissionFileRepository,
                gradeRepository,
                storageService,
                currentUserProvider,
                auditService
        ) {
            @Override
            protected ZipOutputStream createZipOutputStream(OutputStream out) {
                ZipOutputStream trackingZipOut = new ZipOutputStream(out, StandardCharsets.UTF_8) {
                    @Override
                    public void setLevel(int level) {
                        recordedZipLevel.set(level);
                        super.setLevel(level);
                    }
                };
                trackingZipOut.setLevel(ZIP_COMPRESSION_LEVEL);
                return trackingZipOut;
            }
        };

        GradingController gradingController = new GradingController(gradingService, exportService);
        mockMvc = MockMvcBuilders.standaloneSetup(gradingController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        ownerTeacher = saveUser(2L, "gv.quang", "ThS. Nguyễn Minh Quang", UserRole.TEACHER, null);
        otherTeacher = saveUser(99L, "gv.other", "TS. Lê Văn Khác", UserRole.TEACHER, null);
        studentHiep = saveUser(3L, "sv220001", "Trần Thanh Hiệp", UserRole.STUDENT, "220001");

        classroom = new Classroom(ownerTeacher.getUserId(), 1L, "Lập trình Mạng - N01", "Lớp LAN", "NET2026A");
        classroom.setClassId(10L);
        classroomsById.put(10L, classroom);

        assignment = new Assignment(10L, "Bài tập Socket TCP/UDP", "Mô tả đề bài", DUE_AT, null);
        assignment.setAssignmentId(50L);
        assignment.setStatus(AssignmentStatus.PUBLISHED);
        assignmentsById.put(50L, assignment);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void tc10_upsertDraftAndPublishGrade_transitionsCleanly_andRejectsNonOwnerTeacherWith403() throws Exception {
        Submission submission = saveSubmission(
                100L,
                assignment.getAssignmentId(),
                studentHiep.getUserId(),
                1,
                Instant.parse("2026-12-21T09:00:00Z"),
                DUE_AT
        );

        // 1. Cong bo diem khi chua cham nhap -> 404 GRADE_NOT_FOUND
        authenticateAs(ownerTeacher);
        mockMvc.perform(post("/api/v1/submissions/{id}/grade/publish", submission.getSubmissionId()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("GRADE_NOT_FOUND"));

        // 2. Validate diem vuot bien (> 10.00 hoac < 0.00) -> 400 VALIDATION_ERROR
        mockMvc.perform(put("/api/v1/submissions/{id}/grade", submission.getSubmissionId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":10.50,\"feedback\":\"Quá điểm tối đa\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        // 3. GV khong so huu lop co cham diem -> 403 FORBIDDEN + ghi AuditLog ACCESS_DENIED
        authenticateAs(otherTeacher);
        mockMvc.perform(put("/api/v1/submissions/{id}/grade", submission.getSubmissionId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":9.00,\"feedback\":\"Chấm trái phép\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // SV co cham diem -> 403 FORBIDDEN
        authenticateAs(studentHiep);
        mockMvc.perform(put("/api/v1/submissions/{id}/grade", submission.getSubmissionId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":10.00,\"feedback\":\"Tự chấm\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        assertThat(gradesBySubmissionId).isEmpty();
        assertThat(recordedAuditLogs)
                .extracting(AuditLog::getAction)
                .contains(AuditService.ACTION_ACCESS_DENIED);

        // 4. GV so huu lop cham nhap -> 200 OK, status = DRAFT, publishedAt = null
        authenticateAs(ownerTeacher);
        mockMvc.perform(put("/api/v1/submissions/{id}/grade", submission.getSubmissionId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":9.25,\"feedback\":\"Xử lý Keep-Alive và SHA-256 rất chuẩn.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gradeId").value(501))
                .andExpect(jsonPath("$.submissionId").value(100))
                .andExpect(jsonPath("$.score").value(9.25))
                .andExpect(jsonPath("$.feedback").value("Xử lý Keep-Alive và SHA-256 rất chuẩn."))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.updatedAt").isNotEmpty())
                .andExpect(jsonPath("$.publishedAt").value(nullValue()));

        assertThat(gradesBySubmissionId.get(100L).getUpdatedAt()).isEqualTo(FIXED_NOW);
        assertThat(gradesBySubmissionId.get(100L).getPublishedAt()).isNull();

        // 5. GV khac co cong bo diem hoac xuat CSV cua lop nay -> 403 FORBIDDEN
        authenticateAs(otherTeacher);
        mockMvc.perform(post("/api/v1/submissions/{id}/grade/publish", submission.getSubmissionId()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(get("/api/v1/assignments/{id}/export", assignment.getAssignmentId())
                        .param("type", "grades"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // 6. GV so huu lop cong bo diem -> 200 OK, status = PUBLISHED, publishedAt != null + AuditLog GRADE_PUBLISHED
        authenticateAs(ownerTeacher);
        mockMvc.perform(post("/api/v1/submissions/{id}/grade/publish", submission.getSubmissionId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gradeId").value(501))
                .andExpect(jsonPath("$.submissionId").value(100))
                .andExpect(jsonPath("$.score").value(9.25))
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.publishedAt").isNotEmpty());

        assertThat(gradesBySubmissionId.get(100L).getStatus()).isEqualTo(GradeStatus.PUBLISHED);
        assertThat(gradesBySubmissionId.get(100L).getPublishedAt()).isEqualTo(FIXED_NOW);

        assertThat(recordedAuditLogs)
                .extracting(AuditLog::getAction)
                .contains(AuditService.ACTION_GRADE_PUBLISHED);

        // 7. Cap nhat lai diem sau khi da cong bo -> chuyen ve DRAFT va xoa publishedAt cho toi khi publish lai
        mockMvc.perform(put("/api/v1/submissions/{id}/grade", submission.getSubmissionId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":9.50,\"feedback\":\"Cộng thêm 0.25 điểm phần UDP.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.score").value(9.50))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.publishedAt").value(nullValue()));

        assertThat(gradesBySubmissionId.get(100L).getPublishedAt()).isNull();
    }

    @Test
    void tc11_exportGradesCsv_writesUtf8BomPreservesVietnameseNeutralizesFormulasAndPopulatesLatestPublishedScore()
            throws Exception {
        // SV 1: 220001 - Trần Thanh Hiệp (Attempt 1 PUBLISHED 8.50; Attempt 2 moi nop chua cham -> LatestPublishedScore = 8.50)
        addClassMember(classroom.getClassId(), studentHiep.getUserId(), MemberStatus.ACTIVE);
        Submission hiepAttempt1 = saveSubmission(
                101L, assignment.getAssignmentId(), studentHiep.getUserId(),
                1, Instant.parse("2026-12-21T07:00:00Z"), DUE_AT
        );
        saveGrade(hiepAttempt1.getSubmissionId(), new BigDecimal("8.50"), "Bản 1 tốt", GradeStatus.PUBLISHED);
        saveSubmission(
                102L, assignment.getAssignmentId(), studentHiep.getUserId(),
                2, Instant.parse("2026-12-21T09:30:00Z"), DUE_AT
        );

        // SV 2: 220002 - payload '=CMD|...' va '+1'
        User svFormula1 = saveUser(4L, "sv220002", "=CMD|'/C calc'!A0", UserRole.STUDENT, "220002");
        addClassMember(classroom.getClassId(), svFormula1.getUserId(), MemberStatus.ACTIVE);
        Submission sub2 = saveSubmission(
                103L, assignment.getAssignmentId(), svFormula1.getUserId(),
                1, Instant.parse("2026-12-21T08:00:00Z"), DUE_AT
        );
        saveGrade(sub2.getSubmissionId(), new BigDecimal("7.00"), "+1 điểm thưởng", GradeStatus.DRAFT);

        // SV 3: 220003 - Đặng Văn Ánh (nop tre IsLate=true, Attempt 1 PUBLISHED 7.25, Attempt 2 DRAFT 8.00 kem '-2')
        User svAnh = saveUser(5L, "sv220003", "Đặng Văn Ánh", UserRole.STUDENT, "220003");
        addClassMember(classroom.getClassId(), svAnh.getUserId(), MemberStatus.ACTIVE);
        Submission anhAttempt1 = saveSubmission(
                104L, assignment.getAssignmentId(), svAnh.getUserId(),
                1, Instant.parse("2026-12-21T08:30:00Z"), DUE_AT
        );
        saveGrade(anhAttempt1.getSubmissionId(), new BigDecimal("7.25"), "Đã công bố lần 1", GradeStatus.PUBLISHED);
        Submission anhAttempt2Late = saveSubmission(
                105L, assignment.getAssignmentId(), svAnh.getUserId(),
                2, DUE_AT.plusSeconds(300), DUE_AT
        );
        saveGrade(anhAttempt2Late.getSubmissionId(), new BigDecimal("8.00"), "-2 nộp trễ", GradeStatus.DRAFT);

        // SV 4: 220004 - payload '@SUM' va '\tmalicious'
        User svFormula2 = saveUser(6L, "sv220004", "@SUM(A1:A10)", UserRole.STUDENT, "220004");
        addClassMember(classroom.getClassId(), svFormula2.getUserId(), MemberStatus.ACTIVE);
        Submission sub4 = saveSubmission(
                106L, assignment.getAssignmentId(), svFormula2.getUserId(),
                1, Instant.parse("2026-12-21T09:00:00Z"), DUE_AT
        );
        saveGrade(sub4.getSubmissionId(), new BigDecimal("10.00"), "\tmalicious", GradeStatus.PUBLISHED);

        // SV 5: 220005 - Lê Thị Tiên kem '\rmalicious'
        User svTien = saveUser(7L, "sv220005", "Lê Thị Tiên", UserRole.STUDENT, "220005");
        addClassMember(classroom.getClassId(), svTien.getUserId(), MemberStatus.ACTIVE);
        Submission sub5 = saveSubmission(
                107L, assignment.getAssignmentId(), svTien.getUserId(),
                1, Instant.parse("2026-12-21T09:15:00Z"), DUE_AT
        );
        saveGrade(sub5.getSubmissionId(), new BigDecimal("9.50"), "\rmalicious", GradeStatus.PUBLISHED);

        // SV 6: 220006 - Phạm Quốc Bảo (REMOVED, chua nop bai)
        User svBao = saveUser(8L, "sv220006", "Phạm Quốc Bảo", UserRole.STUDENT, "220006");
        addClassMember(classroom.getClassId(), svBao.getUserId(), MemberStatus.REMOVED);

        authenticateAs(ownerTeacher);

        // Kiem tra type khong hop le -> 400 INVALID_EXPORT_TYPE
        mockMvc.perform(get("/api/v1/assignments/{id}/export", assignment.getAssignmentId())
                        .param("type", "xml"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("INVALID_EXPORT_TYPE"));

        MvcResult csvResult = mockMvc.perform(get("/api/v1/assignments/{id}/export", assignment.getAssignmentId())
                        .param("type", "grades"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn();

        assertThat(csvResult.getResponse().getContentType()).startsWith("text/csv");
        assertThat(csvResult.getResponse().getHeader("Content-Disposition"))
                .contains("attachment; filename=\"grades_assignment_50.csv\"");

        byte[] rawBytes = csvResult.getResponse().getContentAsByteArray();
        assertThat(rawBytes.length).isGreaterThan(3);
        assertThat(rawBytes[0]).isEqualTo((byte) 0xEF);
        assertThat(rawBytes[1]).isEqualTo((byte) 0xBB);
        assertThat(rawBytes[2]).isEqualTo((byte) 0xBF);

        String csvBodyWithoutBom = new String(
                Arrays.copyOfRange(rawBytes, 3, rawBytes.length),
                StandardCharsets.UTF_8
        );

        CSVFormat parserFormat = CSVFormat.DEFAULT.builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .get();
        List<CSVRecord> records;
        try (CSVParser parser = CSVParser.parse(csvBodyWithoutBom, parserFormat)) {
            assertThat(parser.getHeaderNames()).containsExactlyElementsOf(AssignmentExportService.CSV_HEADERS);
            records = parser.getRecords();
        }

        assertThat(records).hasSize(6);

        // Row 0: 220001 - Trần Thanh Hiệp (AttemptNo=2 ungraded, LatestPublishedScore=8.50)
        CSVRecord row0 = records.get(0);
        assertThat(row0.get("StudentCode")).isEqualTo("220001");
        assertThat(row0.get("FullName")).isEqualTo("Trần Thanh Hiệp");
        assertThat(row0.get("MemberStatus")).isEqualTo("ACTIVE");
        assertThat(row0.get("SubmissionStatus")).isEqualTo("SUBMITTED");
        assertThat(row0.get("AttemptNo")).isEqualTo("2");
        assertThat(row0.get("IsLate")).isEqualTo("false");
        assertThat(row0.get("Score")).isEmpty();
        assertThat(row0.get("GradeStatus")).isEqualTo("UNGRADED");
        assertThat(row0.get("LatestPublishedScore")).isEqualTo("8.50");
        assertThat(row0.get("Feedback")).isEmpty();

        // Row 1: 220002 - Formula '=CMD|...' va '+1'
        CSVRecord row1 = records.get(1);
        assertThat(row1.get("StudentCode")).isEqualTo("220002");
        assertThat(row1.get("FullName")).isEqualTo("'=CMD|'/C calc'!A0");
        assertThat(row1.get("Score")).isEqualTo("7.00");
        assertThat(row1.get("GradeStatus")).isEqualTo("DRAFT");
        assertThat(row1.get("LatestPublishedScore")).isEmpty();
        assertThat(row1.get("Feedback")).isEqualTo("'+1 điểm thưởng");

        // Row 2: 220003 - Đặng Văn Ánh (IsLate=true, Attempt 2 DRAFT 8.00, LatestPublishedScore=7.25, '-2 nộp trễ')
        CSVRecord row2 = records.get(2);
        assertThat(row2.get("StudentCode")).isEqualTo("220003");
        assertThat(row2.get("FullName")).isEqualTo("Đặng Văn Ánh");
        assertThat(row2.get("AttemptNo")).isEqualTo("2");
        assertThat(row2.get("IsLate")).isEqualTo("true");
        assertThat(row2.get("Score")).isEqualTo("8.00");
        assertThat(row2.get("GradeStatus")).isEqualTo("DRAFT");
        assertThat(row2.get("LatestPublishedScore")).isEqualTo("7.25");
        assertThat(row2.get("Feedback")).isEqualTo("'-2 nộp trễ");

        // Row 3: 220004 - Formula '@SUM...' va '\tmalicious'
        CSVRecord row3 = records.get(3);
        assertThat(row3.get("FullName")).isEqualTo("'@SUM(A1:A10)");
        assertThat(row3.get("Score")).isEqualTo("10.00");
        assertThat(row3.get("GradeStatus")).isEqualTo("PUBLISHED");
        assertThat(row3.get("LatestPublishedScore")).isEqualTo("10.00");
        assertThat(row3.get("Feedback")).isEqualTo("'\tmalicious");

        // Row 4: 220005 - Formula '\rmalicious'
        CSVRecord row4 = records.get(4);
        assertThat(row4.get("FullName")).isEqualTo("Lê Thị Tiên");
        assertThat(row4.get("Feedback")).isEqualTo("'\rmalicious");

        // Row 5: 220006 - REMOVED & NOT_SUBMITTED
        CSVRecord row5 = records.get(5);
        assertThat(row5.get("StudentCode")).isEqualTo("220006");
        assertThat(row5.get("MemberStatus")).isEqualTo("REMOVED");
        assertThat(row5.get("SubmissionStatus")).isEqualTo("NOT_SUBMITTED");
        assertThat(row5.get("AttemptNo")).isEmpty();
        assertThat(row5.get("Score")).isEmpty();
    }

    @Test
    void tc11_tc16_exportFilesZip_usesBestSpeedOmitsContentLengthAndDeduplicatesVietnameseEntries()
            throws Exception {
        User svAnh = saveUser(5L, "sv220002", "Đặng Văn Ánh", UserRole.STUDENT, "220002");

        // Attempt 1 cu cua SV Hiep (KHONG duoc xuat vao ZIP vi da co Attempt 2 moi hon)
        Submission hiepOldAttempt = saveSubmission(
                201L, assignment.getAssignmentId(), studentHiep.getUserId(),
                1, Instant.parse("2026-12-21T07:00:00Z"), DUE_AT
        );
        saveStoredSubmissionFile(
                1L, hiepOldAttempt.getSubmissionId(),
                "old_attempt_v1.txt", "2026/12/old-v1",
                "Old attempt content".getBytes(StandardCharsets.UTF_8)
        );

        // Attempt 2 moi nhat cua SV Hiep: 3 tep trung ten 'report.pdf' + 1 tep tieng Viet co chữ Đ/đ
        Submission hiepLatestAttempt = saveSubmission(
                202L, assignment.getAssignmentId(), studentHiep.getUserId(),
                2, Instant.parse("2026-12-21T09:00:00Z"), DUE_AT
        );
        byte[] pdfBytes1 = "PDF-CONTENT-FIRST".getBytes(StandardCharsets.UTF_8);
        byte[] pdfBytes2 = "PDF-CONTENT-SECOND-COLLISION".getBytes(StandardCharsets.UTF_8);
        byte[] pdfBytes3 = "PDF-CONTENT-THIRD-COLLISION".getBytes(StandardCharsets.UTF_8);
        byte[] vietnameseDocBytes = "DOCX-BÁO-CÁO-ĐỒ-ÁN-MẠNG-LAN".getBytes(StandardCharsets.UTF_8);

        saveStoredSubmissionFile(2L, hiepLatestAttempt.getSubmissionId(), "report.pdf", "2026/12/f-1", pdfBytes1);
        saveStoredSubmissionFile(3L, hiepLatestAttempt.getSubmissionId(), "report.pdf", "2026/12/f-2", pdfBytes2);
        saveStoredSubmissionFile(4L, hiepLatestAttempt.getSubmissionId(), "report.pdf", "2026/12/f-3", pdfBytes3);
        saveStoredSubmissionFile(
                5L,
                hiepLatestAttempt.getSubmissionId(),
                "Báo cáo Đồ án - Đặng hiệp.docx",
                "2026/12/f-4",
                vietnameseDocBytes
        );

        // Attempt 1 cua SV Đặng Văn Ánh
        Submission anhAttempt = saveSubmission(
                203L, assignment.getAssignmentId(), svAnh.getUserId(),
                1, Instant.parse("2026-12-21T09:10:00Z"), DUE_AT
        );
        byte[] javaBytes = "public class UdpClient {}".getBytes(StandardCharsets.UTF_8);
        saveStoredSubmissionFile(6L, anhAttempt.getSubmissionId(), "UdpClient.java", "2026/12/f-5", javaBytes);

        authenticateAs(ownerTeacher);

        MvcResult zipResult = mockMvc.perform(get("/api/v1/assignments/{id}/export", assignment.getAssignmentId())
                        .param("type", "files"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/zip"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn();

        // Kiem tra Deflater.BEST_SPEED (= 1) va KHONG dat Content-Length (de Tomcat stream chunked)
        assertThat(AssignmentExportService.ZIP_COMPRESSION_LEVEL).isEqualTo(Deflater.BEST_SPEED);
        assertThat(recordedZipLevel.get()).isEqualTo(Deflater.BEST_SPEED);
        assertThat(zipResult.getResponse().getHeader("Content-Length")).isNull();
        assertThat(zipResult.getResponse().getHeader("Content-Disposition"))
                .contains("attachment; filename=\"submissions_assignment_50.zip\"");

        byte[] zipPayload = zipResult.getResponse().getContentAsByteArray();
        Map<String, byte[]> extractedEntries = new LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(
                new ByteArrayInputStream(zipPayload),
                StandardCharsets.UTF_8
        )) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                extractedEntries.put(entry.getName(), zis.readAllBytes());
                zis.closeEntry();
            }
        }

        assertThat(extractedEntries.keySet()).containsExactly(
                "220001_Tran_Thanh_Hiep/report.pdf",
                "220001_Tran_Thanh_Hiep/report(2).pdf",
                "220001_Tran_Thanh_Hiep/report(3).pdf",
                "220001_Tran_Thanh_Hiep/Bao_cao_Do_an_Dang_hiep.docx",
                "220002_Dang_Van_Anh/UdpClient.java"
        );
        assertThat(extractedEntries.get("220001_Tran_Thanh_Hiep/report.pdf")).isEqualTo(pdfBytes1);
        assertThat(extractedEntries.get("220001_Tran_Thanh_Hiep/report(2).pdf")).isEqualTo(pdfBytes2);
        assertThat(extractedEntries.get("220001_Tran_Thanh_Hiep/report(3).pdf")).isEqualTo(pdfBytes3);
        assertThat(extractedEntries.get("220001_Tran_Thanh_Hiep/Bao_cao_Do_an_Dang_hiep.docx"))
                .isEqualTo(vietnameseDocBytes);
        assertThat(extractedEntries.get("220002_Dang_Van_Anh/UdpClient.java")).isEqualTo(javaBytes);
    }

    private void stubRepositories() {
        when(auditLogRepository.save(any(AuditLog.class))).thenAnswer(inv -> {
            AuditLog log = inv.getArgument(0);
            recordedAuditLogs.add(log);
            return log;
        });

        when(userRepository.findById(any(Long.class)))
                .thenAnswer(inv -> Optional.ofNullable(usersById.get(inv.<Long>getArgument(0))));
        when(userRepository.findAllById(anyIterable())).thenAnswer(inv -> {
            Iterable<Long> ids = inv.getArgument(0);
            List<User> found = new ArrayList<>();
            for (Long id : ids) {
                User u = usersById.get(id);
                if (u != null) {
                    found.add(u);
                }
            }
            return found;
        });

        when(classroomRepository.findById(any(Long.class)))
                .thenAnswer(inv -> Optional.ofNullable(classroomsById.get(inv.<Long>getArgument(0))));
        when(assignmentRepository.findById(any(Long.class)))
                .thenAnswer(inv -> Optional.ofNullable(assignmentsById.get(inv.<Long>getArgument(0))));

        when(classMemberRepository.findByIdClassIdAndStatus(any(Long.class), any(MemberStatus.class)))
                .thenAnswer(inv -> {
                    Long cid = inv.getArgument(0);
                    MemberStatus st = inv.getArgument(1);
                    return classMembers.stream()
                            .filter(cm -> Objects.equals(cm.getId().getClassId(), cid) && cm.getStatus() == st)
                            .toList();
                });

        when(submissionRepository.findById(any(Long.class)))
                .thenAnswer(inv -> Optional.ofNullable(submissionsById.get(inv.<Long>getArgument(0))));
        when(submissionRepository.findByAssignmentIdOrderByStudentIdAscAttemptNoDesc(any(Long.class)))
                .thenAnswer(inv -> {
                    Long aid = inv.getArgument(0);
                    return submissionsById.values().stream()
                            .filter(s -> Objects.equals(s.getAssignmentId(), aid))
                            .toList();
                });

        when(submissionFileRepository.findBySubmissionIdIn(anyList()))
                .thenAnswer(inv -> {
                    List<Long> subIds = inv.getArgument(0);
                    return submissionFiles.stream()
                            .filter(sf -> subIds.contains(sf.getSubmissionId()))
                            .toList();
                });

        when(gradeRepository.findBySubmissionId(any(Long.class)))
                .thenAnswer(inv -> Optional.ofNullable(gradesBySubmissionId.get(inv.<Long>getArgument(0))));
        when(gradeRepository.findBySubmissionIdIn(anyList()))
                .thenAnswer(inv -> {
                    List<Long> subIds = inv.getArgument(0);
                    List<Grade> found = new ArrayList<>();
                    for (Long sid : subIds) {
                        Grade g = gradesBySubmissionId.get(sid);
                        if (g != null) {
                            found.add(g);
                        }
                    }
                    return found;
                });
        when(gradeRepository.save(any(Grade.class))).thenAnswer(inv -> {
            Grade g = inv.getArgument(0);
            if (g.getGradeId() == null) {
                g.setGradeId(gradeIdSequence.incrementAndGet());
            }
            gradesBySubmissionId.put(g.getSubmissionId(), g);
            return g;
        });
    }

    private void authenticateAs(User user) {
        AuthenticatedUser principal = AuthenticatedUser.from(user);
        UsernamePasswordAuthenticationToken token =
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        SecurityContextHolder.getContext().setAuthentication(token);
    }

    private User saveUser(Long userId, String username, String fullName, UserRole role, String studentCode) {
        User user = new User(username, "$2a$10$hash", fullName, role, studentCode, null);
        user.setUserId(userId);
        user.setIsActive(Boolean.TRUE);
        usersById.put(userId, user);
        return user;
    }

    private void addClassMember(Long classId, Long studentId, MemberStatus status) {
        ClassMember member = new ClassMember(classId, studentId);
        member.setStatus(status);
        classMembers.add(member);
    }

    private Submission saveSubmission(
            Long submissionId,
            Long assignmentId,
            Long studentId,
            int attemptNo,
            Instant submittedAt,
            Instant dueAtSnapshot
    ) {
        Submission sub = new Submission(
                assignmentId,
                studentId,
                attemptNo,
                String.format("00000000-0000-4000-8000-%012d", submissionId),
                dueAtSnapshot,
                null
        );
        sub.setSubmissionId(submissionId);
        sub.setSubmittedAt(submittedAt);
        submissionsById.put(submissionId, sub);
        return sub;
    }

    private Grade saveGrade(Long submissionId, BigDecimal score, String feedback, GradeStatus status) {
        Grade grade = new Grade(submissionId, score, feedback);
        grade.setGradeId(gradeIdSequence.incrementAndGet());
        grade.setStatus(status);
        grade.setUpdatedAt(FIXED_NOW);
        if (status == GradeStatus.PUBLISHED) {
            grade.setPublishedAt(FIXED_NOW);
        }
        gradesBySubmissionId.put(submissionId, grade);
        return grade;
    }

    private void saveStoredSubmissionFile(
            Long fileId,
            Long submissionId,
            String originalName,
            String storageKey,
            byte[] payload
    ) throws IOException {
        Path diskTarget = storageService.resolveStoragePath(storageKey);
        Files.createDirectories(diskTarget.getParent());
        Files.write(diskTarget, payload);

        SubmissionFile sf = new SubmissionFile(
                submissionId,
                originalName,
                storageKey,
                (long) payload.length,
                "a".repeat(64)
        );
        sf.setSubmissionFileId(fileId);
        sf.setCreatedAt(FIXED_NOW.plusSeconds(fileId));
        submissionFiles.add(sf);
    }
}
