package com.lan.assignment.assignment;

import com.lan.assignment.assignment.controller.AssignmentController;
import com.lan.assignment.assignment.entity.Assignment;
import com.lan.assignment.assignment.entity.AssignmentAllowedExtension;
import com.lan.assignment.assignment.entity.AssignmentFile;
import com.lan.assignment.assignment.entity.AssignmentStatus;
import com.lan.assignment.assignment.repository.AssignmentAllowedExtensionRepository;
import com.lan.assignment.assignment.repository.AssignmentFileRepository;
import com.lan.assignment.assignment.repository.AssignmentRepository;
import com.lan.assignment.assignment.service.AssignmentService;
import com.lan.assignment.audit.service.AuditService;
import com.lan.assignment.auth.security.CurrentUserProvider;
import com.lan.assignment.classroom.entity.ClassMember;
import com.lan.assignment.classroom.entity.ClassStatus;
import com.lan.assignment.classroom.entity.Classroom;
import com.lan.assignment.classroom.entity.MemberStatus;
import com.lan.assignment.classroom.repository.ClassMemberRepository;
import com.lan.assignment.classroom.repository.ClassroomRepository;
import com.lan.assignment.common.config.AppProperties;
import com.lan.assignment.common.error.GlobalExceptionHandler;
import com.lan.assignment.common.network.HttpDownloadHelper;
import com.lan.assignment.common.storage.StorageService;
import com.lan.assignment.common.storage.TikaFileValidator;
import com.lan.assignment.submission.repository.SubmissionRepository;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionOperations;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Unit & MockMvc slice tests cho H2-1 (Assignment CRUD, RBAC, FC-03.01 immutability sau khi co bai nop,
 * upload/delete tep de bai voi Tika + ATOMIC_MOVE + cleanup khi DB loi, va HTTP/1.1 streaming download
 * ho tro ETag/304 + Range/206/416 + RFC 5987 + AuditLogs).
 */
class AssignmentServiceAndProtocolTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-21T09:00:00Z");
    private static final List<String> DEFAULT_EXTENSIONS = List.of(
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
            "txt", "md", "csv", "zip", "java", "py", "c", "cpp", "sql", "png", "jpg"
    );

    @TempDir
    Path tempDir;

    private AssignmentRepository assignmentRepository;
    private AssignmentFileRepository assignmentFileRepository;
    private AssignmentAllowedExtensionRepository allowedExtensionRepository;
    private ClassroomRepository classroomRepository;
    private ClassMemberRepository classMemberRepository;
    private SubmissionRepository submissionRepository;
    private CurrentUserProvider currentUserProvider;
    private AuditService auditService;

    private StorageService storageService;
    private MockMvc mockMvc;

    private final Map<Long, Classroom> classes = new ConcurrentHashMap<>();
    private final Map<String, ClassMember> members = new ConcurrentHashMap<>();
    private final Map<Long, Assignment> assignments = new ConcurrentHashMap<>();
    private final Map<Long, List<AssignmentAllowedExtension>> extensionsByAssignment = new ConcurrentHashMap<>();
    private final Map<Long, AssignmentFile> filesById = new ConcurrentHashMap<>();
    private final AtomicLong assignmentIdSeq = new AtomicLong(100L);
    private final AtomicLong fileIdSeq = new AtomicLong(500L);
    private final AtomicBoolean failNextFileSave = new AtomicBoolean(false);
    private final Map<Long, Boolean> hasSubmissionsByAssignment = new ConcurrentHashMap<>();

    private User adminUser;
    private User ownerTeacher;
    private User otherTeacher;
    private User activeStudent;
    private User outsiderStudent;

    @BeforeEach
    void setUp() throws IOException {
        assignmentRepository = Mockito.mock(AssignmentRepository.class);
        assignmentFileRepository = Mockito.mock(AssignmentFileRepository.class);
        allowedExtensionRepository = Mockito.mock(AssignmentAllowedExtensionRepository.class);
        classroomRepository = Mockito.mock(ClassroomRepository.class);
        classMemberRepository = Mockito.mock(ClassMemberRepository.class);
        submissionRepository = Mockito.mock(SubmissionRepository.class);
        currentUserProvider = Mockito.mock(CurrentUserProvider.class);
        auditService = Mockito.mock(AuditService.class);

        AppProperties props = new AppProperties(
                new AppProperties.Discovery(false, 8081, "", "DISCOVER_ASSIGNMENT_LAN"),
                new AppProperties.Storage(tempDir.toString(), 1024L, 5, 52_428_800L, DEFAULT_EXTENSIONS)
        );
        TikaFileValidator tikaValidator = new TikaFileValidator(props);
        storageService = new StorageService(props, tikaValidator);
        HttpDownloadHelper downloadHelper = new HttpDownloadHelper();

        wireInMemoryRepositories();

        AssignmentService assignmentService = new AssignmentService(
                assignmentRepository,
                assignmentFileRepository,
                allowedExtensionRepository,
                classroomRepository,
                classMemberRepository,
                submissionRepository,
                storageService,
                downloadHelper,
                currentUserProvider,
                auditService,
                props,
                TransactionOperations.withoutTransaction(),
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );

        AssignmentController controller = new AssignmentController(assignmentService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        adminUser = buildUser(1L, "admin", UserRole.ADMIN);
        ownerTeacher = buildUser(2L, "gv.quang", UserRole.TEACHER);
        otherTeacher = buildUser(9L, "gv.khac", UserRole.TEACHER);
        activeStudent = buildUser(3L, "sv220001", UserRole.STUDENT);
        outsiderStudent = buildUser(4L, "sv220099", UserRole.STUDENT);

        Classroom activeClass = new Classroom(2L, 1L, "Lập trình Mạng máy tính - N01", "Lớp LAN", "NET2026A");
        activeClass.setClassId(10L);
        activeClass.setStatus(ClassStatus.ACTIVE);
        classes.put(10L, activeClass);

        Classroom archivedClass = new Classroom(2L, 1L, "Lớp cũ đã lưu trữ", "Học kỳ trước", "OLD2025A");
        archivedClass.setClassId(11L);
        archivedClass.setStatus(ClassStatus.ARCHIVED);
        classes.put(11L, archivedClass);

        ClassMember member = new ClassMember(10L, 3L);
        member.setStatus(MemberStatus.ACTIVE);
        members.put("10:3", member);
    }

    @Test
    void createValidateAndListAssignmentsWithStrictRbacFiltering() throws Exception {
        when(currentUserProvider.getCurrentUser()).thenReturn(ownerTeacher);

        // 1. Khong cho phep tao bai tap trong lop ARCHIVED -> 409 CLASS_ARCHIVED
        mockMvc.perform(post("/api/v1/classes/11/assignments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bài tập lớp cũ",
                                  "description": "Mô tả",
                                  "dueAt": "2026-12-25T12:00:00Z"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLASS_ARCHIVED"));

        // 2. Kiem tra lateUntil <= dueAt -> 400 INVALID_DEADLINE
        mockMvc.perform(post("/api/v1/classes/10/assignments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bài tập hạn sai",
                                  "description": "Mô tả",
                                  "dueAt": "2026-12-25T12:00:00Z",
                                  "lateUntil": "2026-12-25T12:00:00Z"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DEADLINE"));

        // 3. Kiem tra duoi tep khong thuoc defaultAllowedExtensions -> 400 INVALID_EXTENSION
        mockMvc.perform(post("/api/v1/classes/10/assignments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bài tập đuôi cấm",
                                  "description": "Mô tả",
                                  "dueAt": "2026-12-25T12:00:00Z",
                                  "allowedExtensions": ["pdf", ".exe"]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_EXTENSION"));

        // 4. Tao 2 bai tap DRAFT hop le, sau do publish bai thu 2
        mockMvc.perform(post("/api/v1/classes/10/assignments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bài thực hành 01 (Nháp)",
                                  "description": "Bản nháp chưa công bố",
                                  "dueAt": "2026-12-24T12:00:00Z",
                                  "allowedExtensions": [".PDF", "Zip", "java"]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assignmentId").value(101))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.isLocked").value(false))
                .andExpect(jsonPath("$.allowedExtensions[0]").value("pdf"))
                .andExpect(jsonPath("$.allowedExtensions[1]").value("zip"))
                .andExpect(jsonPath("$.allowedExtensions[2]").value("java"));

        mockMvc.perform(post("/api/v1/classes/10/assignments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bài thực hành 02 (Công bố)",
                                  "description": "Đã mở cho sinh viên",
                                  "dueAt": "2026-12-26T12:00:00Z",
                                  "lateUntil": "2026-12-26T18:00:00Z",
                                  "allowedExtensions": ["pdf", "md"]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assignmentId").value(102));

        mockMvc.perform(post("/api/v1/assignments/102/publish"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));

        // 5. TEACHER so huu lop & ADMIN thay ca 2 bai tap (DRAFT + PUBLISHED)
        mockMvc.perform(get("/api/v1/classes/10/assignments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        when(currentUserProvider.getCurrentUser()).thenReturn(adminUser);
        mockMvc.perform(get("/api/v1/classes/10/assignments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        // 6. STUDENT ACTIVE trong lop CHI thay bai PUBLISHED (1 bai), truy cap bai DRAFT 101 bi 403 + ACCESS_DENIED
        when(currentUserProvider.getCurrentUser()).thenReturn(activeStudent);
        mockMvc.perform(get("/api/v1/classes/10/assignments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].assignmentId").value(102))
                .andExpect(jsonPath("$[0].status").value("PUBLISHED"));

        clearInvocations(auditService);
        mockMvc.perform(get("/api/v1/assignments/101"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verify(auditService).logAccessDenied(eq(3L), eq("ASSIGNMENT"), eq(101L), any(), any());

        // 7. STUDENT ngoai lop & TEACHER khac bi 403 + ACCESS_DENIED
        when(currentUserProvider.getCurrentUser()).thenReturn(outsiderStudent);
        clearInvocations(auditService);
        mockMvc.perform(get("/api/v1/classes/10/assignments"))
                .andExpect(status().isForbidden());
        verify(auditService).logAccessDenied(eq(4L), eq("CLASS"), eq(10L), any(), any());

        when(currentUserProvider.getCurrentUser()).thenReturn(otherTeacher);
        clearInvocations(auditService);
        mockMvc.perform(get("/api/v1/classes/10/assignments"))
                .andExpect(status().isForbidden());
        verify(auditService).logAccessDenied(eq(9L), eq("CLASS"), eq(10L), any(), any());
    }

    @Test
    void publishPastDeadlineRejected_lockUnlockAndArchiveLifecycle() throws Exception {
        when(currentUserProvider.getCurrentUser()).thenReturn(ownerTeacher);

        // Tao bai tap co dueAt nam trong qua khu so voi FIXED_NOW (2026-12-21T09:00:00Z)
        mockMvc.perform(post("/api/v1/classes/10/assignments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bài tập quá hạn",
                                  "description": "Mô tả",
                                  "dueAt": "2026-12-20T08:00:00Z"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assignmentId").value(101));

        // Publish that bai voi 400 DEADLINE_IN_PAST
        mockMvc.perform(post("/api/v1/assignments/101/publish"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DEADLINE_IN_PAST"));

        // Cap nhat dueAt sang tuong lai roi publish thanh cong
        mockMvc.perform(put("/api/v1/assignments/101")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bài tập hợp lệ",
                                  "description": "Mô tả đã sửa hạn",
                                  "dueAt": "2026-12-23T10:00:00Z",
                                  "lateUntil": "2026-12-23T14:00:00Z",
                                  "allowedExtensions": ["pdf", "zip"]
                                }
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/assignments/101/publish"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));

        // Lock & Unlock
        mockMvc.perform(patch("/api/v1/assignments/101/lock")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"locked\": true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isLocked").value(true));

        mockMvc.perform(patch("/api/v1/assignments/101/lock")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"locked\": false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isLocked").value(false));

        // Archive -> khong the edit hay lock nua (409 ASSIGNMENT_ARCHIVED)
        mockMvc.perform(patch("/api/v1/assignments/101/archive"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));

        mockMvc.perform(patch("/api/v1/assignments/101/lock")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"locked\": true}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ASSIGNMENT_ARCHIVED"));
    }

    @Test
    void fc0301WhenSubmissionsExistOnlyDueAtAndLateUntilCanChange() throws Exception {
        when(currentUserProvider.getCurrentUser()).thenReturn(ownerTeacher);

        mockMvc.perform(post("/api/v1/classes/10/assignments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bài tập Socket TCP",
                                  "description": "Viết chương trình truyền tệp qua LAN",
                                  "dueAt": "2026-12-22T12:00:00Z",
                                  "lateUntil": "2026-12-22T16:00:00Z",
                                  "allowedExtensions": ["pdf", "zip"]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assignmentId").value(101));

        // Danh dau da co sinh vien nop bai
        hasSubmissionsByAssignment.put(101L, true);

        // 1. Doi title -> 409 ASSIGNMENT_HAS_SUBMISSIONS
        mockMvc.perform(put("/api/v1/assignments/101")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Đổi tiêu đề trái phép",
                                  "description": "Viết chương trình truyền tệp qua LAN",
                                  "dueAt": "2026-12-23T12:00:00Z",
                                  "lateUntil": "2026-12-23T16:00:00Z",
                                  "allowedExtensions": ["pdf", "zip"]
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ASSIGNMENT_HAS_SUBMISSIONS"));

        // 2. Doi allowedExtensions -> 409 ASSIGNMENT_HAS_SUBMISSIONS
        mockMvc.perform(put("/api/v1/assignments/101")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bài tập Socket TCP",
                                  "description": "Viết chương trình truyền tệp qua LAN",
                                  "dueAt": "2026-12-23T12:00:00Z",
                                  "lateUntil": "2026-12-23T16:00:00Z",
                                  "allowedExtensions": ["pdf"]
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ASSIGNMENT_HAS_SUBMISSIONS"));

        // 3. Upload them tep de bai -> 409 ASSIGNMENT_HAS_SUBMISSIONS
        byte[] pdfBytes = "%PDF-1.7\n1 0 obj\n<<>>\nendobj\n".getBytes(StandardCharsets.US_ASCII);
        MockMultipartFile samplePdf = new MockMultipartFile("files", "DeBai.pdf", "application/pdf", pdfBytes);
        mockMvc.perform(multipart("/api/v1/assignments/101/files").file(samplePdf))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ASSIGNMENT_HAS_SUBMISSIONS"));

        // 4. Chi doi dueAt va lateUntil -> THANH CONG 200 OK
        mockMvc.perform(put("/api/v1/assignments/101")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bài tập Socket TCP",
                                  "description": "Viết chương trình truyền tệp qua LAN",
                                  "dueAt": "2026-12-25T12:00:00Z",
                                  "lateUntil": "2026-12-25T18:00:00Z",
                                  "allowedExtensions": ["zip", "pdf"]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dueAt").value("2026-12-25T12:00:00Z"))
                .andExpect(jsonPath("$.lateUntil").value("2026-12-25T18:00:00Z"));
    }

    @Test
    void uploadDeleteAndDbFailureCleansUpMovedStorageFiles() throws Exception {
        when(currentUserProvider.getCurrentUser()).thenReturn(ownerTeacher);

        mockMvc.perform(post("/api/v1/classes/10/assignments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bài thực hành 03",
                                  "description": "Tải tệp đề bài và nộp bài",
                                  "dueAt": "2026-12-24T12:00:00Z"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assignmentId").value(101));

        byte[] validPdf = "%PDF-1.7\n% De bai thuc hanh mang LAN\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF\n"
                .getBytes(StandardCharsets.US_ASCII);

        // 1. Gia lap DB nem loi khi saveAll -> tep da ATOMIC_MOVE sang storage/ phai bi xoa sach
        failNextFileSave.set(true);
        MockMultipartFile rollbackPdf = new MockMultipartFile(
                "files",
                "Đề bài lỗi DB.pdf",
                "application/pdf",
                validPdf
        );
        mockMvc.perform(multipart("/api/v1/assignments/101/files").file(rollbackPdf))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

        assertEquals(0L, countRegularFilesRecursively(storageService.getTmpDir()));
        assertEquals(0L, countRegularFilesRecursively(storageService.getStorageDir()),
                "Moved file in storage/ must be cleaned up when DB save throws");

        // 2. Upload thanh cong tep PDF tieng Viet
        String expectedSha256 = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(validPdf)
        );
        MockMultipartFile goodPdf = new MockMultipartFile(
                "files",
                "Đề bài Thực hành 03.pdf",
                "application/pdf",
                validPdf
        );
        mockMvc.perform(multipart("/api/v1/assignments/101/files").file(goodPdf))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].fileId").value(501))
                .andExpect(jsonPath("$[0].originalName").value("Đề bài Thực hành 03.pdf"))
                .andExpect(jsonPath("$[0].sizeBytes").value(validPdf.length))
                .andExpect(jsonPath("$[0].sha256").value(expectedSha256))
                .andExpect(jsonPath("$[0].downloadUrl").value("/api/v1/assignment-files/501/download"));

        assertEquals(1L, countRegularFilesRecursively(storageService.getStorageDir()));

        // 3. Xoa tep de bai truoc khi co bai nop -> 204 No Content & xoa tep vat ly
        mockMvc.perform(delete("/api/v1/assignments/101/files/501"))
                .andExpect(status().isNoContent());

        assertEquals(0L, countRegularFilesRecursively(storageService.getStorageDir()));
    }

    @Test
    void downloadAssignmentFileSupportsEtag304Range206Range416VietnameseHeadersAndAuditLogs() throws Exception {
        when(currentUserProvider.getCurrentUser()).thenReturn(ownerTeacher);

        mockMvc.perform(post("/api/v1/classes/10/assignments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bài thực hành HTTP/1.1",
                                  "description": "Kiểm chứng ETag 304 và Range 206",
                                  "dueAt": "2026-12-26T12:00:00Z"
                                }
                                """))
                .andExpect(status().isCreated());

        byte[] content = ("%PDF-1.7\n"
                + "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz\n"
                + "%%EOF\n").getBytes(StandardCharsets.US_ASCII);
        String sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        String strongEtag = "\"" + sha256 + "\"";

        MockMultipartFile pdfFile = new MockMultipartFile(
                "files",
                "Đề bài Mạng máy tính.pdf",
                "application/pdf",
                content
        );
        mockMvc.perform(multipart("/api/v1/assignments/101/files").file(pdfFile))
                .andExpect(status().isCreated());

        // Khi bai tap con o DRAFT, sinh vien ACTIVE tai tep se bi 403 + ACCESS_DENIED
        when(currentUserProvider.getCurrentUser()).thenReturn(activeStudent);
        clearInvocations(auditService);
        mockMvc.perform(get("/api/v1/assignment-files/501/download"))
                .andExpect(status().isForbidden());
        verify(auditService).logAccessDenied(eq(3L), eq("ASSIGNMENT_FILE"), eq(501L), any(), any());

        // Giao vien publish bai tap
        when(currentUserProvider.getCurrentUser()).thenReturn(ownerTeacher);
        mockMvc.perform(post("/api/v1/assignments/101/publish"))
                .andExpect(status().isOk());

        // 1. Sinh vien ACTIVE tai full 200 OK -> ETag, Accept-Ranges, RFC 5987 filename*, Audit DOWNLOAD
        when(currentUserProvider.getCurrentUser()).thenReturn(activeStudent);
        clearInvocations(auditService);
        MvcResult fullRes = mockMvc.perform(get("/api/v1/assignment-files/501/download"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, strongEtag))
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn();

        assertArrayEquals(content, fullRes.getResponse().getContentAsByteArray());
        String disposition = fullRes.getResponse().getHeader(HttpHeaders.CONTENT_DISPOSITION);
        assertTrue(disposition != null && disposition.startsWith("attachment;") && disposition.contains("filename*=UTF-8''"),
                "Content-Disposition must include attachment and RFC 5987 UTF-8 filename*");
        verify(auditService).log(
                eq(3L),
                eq(AuditService.ACTION_DOWNLOAD),
                eq("ASSIGNMENT_FILE"),
                eq(501L),
                any(HttpServletRequest.class),
                any()
        );

        // 1b. Xem truc tiep tren man hinh (?inline=true) -> Content-Disposition: inline, application/pdf, khong spam Audit DOWNLOAD
        clearInvocations(auditService);
        MvcResult inlineRes = mockMvc.perform(get("/api/v1/assignment-files/501/download")
                        .param("inline", "true"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PDF_VALUE))
                .andReturn();
        String inlineDisposition = inlineRes.getResponse().getHeader(HttpHeaders.CONTENT_DISPOSITION);
        assertTrue(inlineDisposition != null && inlineDisposition.startsWith("inline;"),
                "Inline preview must set Content-Disposition: inline");
        verify(auditService, never()).log(
                anyLong(),
                eq(AuditService.ACTION_DOWNLOAD),
                any(),
                anyLong(),
                any(HttpServletRequest.class),
                any()
        );

        // 2. Conditional GET voi If-None-Match khop ETag -> 304 Not Modified, body rong, khong ghi DOWNLOAD
        clearInvocations(auditService);
        MvcResult cachedRes = mockMvc.perform(get("/api/v1/assignment-files/501/download")
                        .header(HttpHeaders.IF_NONE_MATCH, strongEtag))
                .andExpect(status().isNotModified())
                .andExpect(header().string(HttpHeaders.ETAG, strongEtag))
                .andReturn();
        assertEquals(0, cachedRes.getResponse().getContentAsByteArray().length);
        verify(auditService, never()).log(
                anyLong(),
                eq(AuditService.ACTION_DOWNLOAD),
                any(),
                anyLong(),
                any(HttpServletRequest.class),
                any()
        );

        // 3. Partial GET voi Range: bytes=9-28 -> 206 Partial Content, dung 20 byte + Audit DOWNLOAD
        clearInvocations(auditService);
        MvcResult rangeRes = mockMvc.perform(get("/api/v1/assignment-files/501/download")
                        .header(HttpHeaders.RANGE, "bytes=9-28"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 9-28/" + content.length))
                .andReturn();
        assertArrayEquals(Arrays.copyOfRange(content, 9, 29), rangeRes.getResponse().getContentAsByteArray());
        verify(auditService).log(
                eq(3L),
                eq(AuditService.ACTION_DOWNLOAD),
                eq("ASSIGNMENT_FILE"),
                eq(501L),
                any(HttpServletRequest.class),
                any()
        );

        // 4. Out-of-bounds Range -> 416 Range Not Satisfiable
        mockMvc.perform(get("/api/v1/assignment-files/501/download")
                        .header(HttpHeaders.RANGE, "bytes=99999-100000"))
                .andExpect(status().isRequestedRangeNotSatisfiable())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes */" + content.length));

        // 5. Sinh vien ngoai lop -> 403 FORBIDDEN + Audit ACCESS_DENIED
        when(currentUserProvider.getCurrentUser()).thenReturn(outsiderStudent);
        clearInvocations(auditService);
        mockMvc.perform(get("/api/v1/assignment-files/501/download"))
                .andExpect(status().isForbidden());
        verify(auditService).logAccessDenied(eq(4L), eq("ASSIGNMENT_FILE"), eq(501L), any(), any());
    }

    private void wireInMemoryRepositories() {
        when(classroomRepository.findById(anyLong()))
                .thenAnswer(inv -> Optional.ofNullable(classes.get(inv.<Long>getArgument(0))));

        when(classMemberRepository.findByIdClassIdAndIdStudentId(anyLong(), anyLong()))
                .thenAnswer(inv -> Optional.ofNullable(
                        members.get(inv.getArgument(0) + ":" + inv.getArgument(1))
                ));

        when(assignmentRepository.save(any(Assignment.class))).thenAnswer(inv -> {
            Assignment a = inv.getArgument(0);
            if (a.getAssignmentId() == null) {
                a.setAssignmentId(assignmentIdSeq.incrementAndGet());
            }
            assignments.put(a.getAssignmentId(), a);
            return a;
        });

        when(assignmentRepository.findById(anyLong()))
                .thenAnswer(inv -> Optional.ofNullable(assignments.get(inv.<Long>getArgument(0))));

        when(assignmentRepository.findByClassIdOrderByDueAtDesc(anyLong())).thenAnswer(inv -> {
            Long cId = inv.getArgument(0);
            return assignments.values().stream()
                    .filter(a -> Objects.equals(a.getClassId(), cId))
                    .sorted(Comparator.comparing(Assignment::getDueAt).reversed())
                    .toList();
        });

        when(assignmentRepository.findByClassIdAndStatusOrderByDueAtDesc(anyLong(), any())).thenAnswer(inv -> {
            Long cId = inv.getArgument(0);
            AssignmentStatus st = inv.getArgument(1);
            return assignments.values().stream()
                    .filter(a -> Objects.equals(a.getClassId(), cId) && a.getStatus() == st)
                    .sorted(Comparator.comparing(Assignment::getDueAt).reversed())
                    .toList();
        });

        when(allowedExtensionRepository.saveAll(anyList())).thenAnswer(inv -> {
            List<AssignmentAllowedExtension> list = inv.getArgument(0);
            for (AssignmentAllowedExtension ext : list) {
                extensionsByAssignment
                        .computeIfAbsent(ext.getId().getAssignmentId(), k -> new ArrayList<>())
                        .add(ext);
            }
            return list;
        });

        when(allowedExtensionRepository.findByIdAssignmentId(anyLong()))
                .thenAnswer(inv -> List.copyOf(
                        extensionsByAssignment.getOrDefault(inv.<Long>getArgument(0), List.of())
                ));

        Mockito.doAnswer(inv -> {
            extensionsByAssignment.remove(inv.<Long>getArgument(0));
            return null;
        }).when(allowedExtensionRepository).deleteByIdAssignmentId(anyLong());

        when(assignmentFileRepository.saveAll(anyList())).thenAnswer(inv -> {
            if (failNextFileSave.getAndSet(false)) {
                throw new RuntimeException("Simulated MySQL write failure");
            }
            List<AssignmentFile> list = inv.getArgument(0);
            for (AssignmentFile f : list) {
                if (f.getAssignmentFileId() == null) {
                    f.setAssignmentFileId(fileIdSeq.incrementAndGet());
                }
                filesById.put(f.getAssignmentFileId(), f);
            }
            return list;
        });

        when(assignmentFileRepository.findById(anyLong()))
                .thenAnswer(inv -> Optional.ofNullable(filesById.get(inv.<Long>getArgument(0))));

        when(assignmentFileRepository.findByAssignmentIdOrderByCreatedAtAsc(anyLong())).thenAnswer(inv -> {
            Long aId = inv.getArgument(0);
            return filesById.values().stream()
                    .filter(f -> Objects.equals(f.getAssignmentId(), aId))
                    .sorted(Comparator.comparing(AssignmentFile::getCreatedAt))
                    .toList();
        });

        Mockito.doAnswer(inv -> {
            AssignmentFile f = inv.getArgument(0);
            filesById.remove(f.getAssignmentFileId());
            return null;
        }).when(assignmentFileRepository).delete(any(AssignmentFile.class));

        when(submissionRepository.existsByAssignmentId(anyLong()))
                .thenAnswer(inv -> Boolean.TRUE.equals(hasSubmissionsByAssignment.get(inv.<Long>getArgument(0))));
    }

    private static User buildUser(Long id, String username, UserRole role) {
        User u = new User(username, "hash", "User " + username, role, null, null);
        u.setUserId(id);
        u.setIsActive(Boolean.TRUE);
        return u;
    }

    private static long countRegularFilesRecursively(Path root) throws IOException {
        if (!Files.exists(root)) {
            return 0L;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile).count();
        }
    }
}
