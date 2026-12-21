package com.lan.assignment.submission;

import com.lan.assignment.assignment.entity.Assignment;
import com.lan.assignment.assignment.entity.AssignmentStatus;
import com.lan.assignment.assignment.repository.AssignmentAllowedExtensionRepository;
import com.lan.assignment.assignment.repository.AssignmentRepository;
import com.lan.assignment.audit.entity.AuditLog;
import com.lan.assignment.audit.repository.AuditLogRepository;
import com.lan.assignment.audit.service.AuditService;
import com.lan.assignment.auth.security.CurrentUserProvider;
import com.lan.assignment.classroom.entity.ClassMember;
import com.lan.assignment.classroom.entity.ClassMemberId;
import com.lan.assignment.classroom.entity.ClassStatus;
import com.lan.assignment.classroom.entity.Classroom;
import com.lan.assignment.classroom.entity.MemberStatus;
import com.lan.assignment.classroom.repository.ClassMemberRepository;
import com.lan.assignment.classroom.repository.ClassroomRepository;
import com.lan.assignment.common.config.AppProperties;
import com.lan.assignment.common.error.GlobalExceptionHandler;
import com.lan.assignment.common.network.HttpDownloadHelper;
import com.lan.assignment.common.storage.StagedFile;
import com.lan.assignment.common.storage.StorageService;
import com.lan.assignment.common.storage.TikaFileValidator;
import com.lan.assignment.grading.entity.Grade;
import com.lan.assignment.grading.entity.GradeStatus;
import com.lan.assignment.grading.repository.GradeRepository;
import com.lan.assignment.submission.controller.SubmissionController;
import com.lan.assignment.submission.entity.RevisionRequest;
import com.lan.assignment.submission.entity.Submission;
import com.lan.assignment.submission.entity.SubmissionFile;
import com.lan.assignment.submission.repository.RevisionRequestRepository;
import com.lan.assignment.submission.repository.SubmissionFileRepository;
import com.lan.assignment.submission.repository.SubmissionRepository;
import com.lan.assignment.submission.service.SubmissionService;
import com.lan.assignment.submission.service.SubmissionTxService;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import com.lan.assignment.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Kiem thu toan dien module H2-2 (Submission 6-step pipeline, SHA-256 + Tika, ClientRequestId,
 * SELECT ... FOR UPDATE concurrency, RevisionRequests, chong IDOR, an diem DRAFT, ETag/304 & Range/206).
 * Su dung Mockito + MockMvc + @TempDir, khong can MySQL dang chay.
 */
class SubmissionPipelineAndIdorTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-21T09:00:00Z");

    @TempDir
    Path tempDir;

    private AssignmentRepository assignmentRepository;
    private AssignmentAllowedExtensionRepository allowedExtensionRepository;
    private ClassroomRepository classroomRepository;
    private ClassMemberRepository classMemberRepository;
    private SubmissionRepository submissionRepository;
    private SubmissionFileRepository submissionFileRepository;
    private RevisionRequestRepository revisionRequestRepository;
    private GradeRepository gradeRepository;
    private UserRepository userRepository;
    private AuditLogRepository auditLogRepository;
    private CurrentUserProvider currentUserProvider;

    private StorageService storageService;
    private SubmissionTxService submissionTxService;
    private SubmissionService submissionService;
    private MutableClock mutableClock;
    private MockMvc mockMvc;

    // In-memory state backing repository mocks
    private final Map<Long, User> users = new ConcurrentHashMap<>();
    private final Map<Long, Classroom> classrooms = new ConcurrentHashMap<>();
    private final Map<ClassMemberId, ClassMember> classMembers = new ConcurrentHashMap<>();
    private final Map<Long, Assignment> assignments = new ConcurrentHashMap<>();
    private final Map<Long, Submission> submissions = new ConcurrentHashMap<>();
    private final Map<Long, SubmissionFile> submissionFiles = new ConcurrentHashMap<>();
    private final Map<Long, RevisionRequest> revisionRequests = new ConcurrentHashMap<>();
    private final Map<Long, Grade> gradesBySubmissionId = new ConcurrentHashMap<>();
    private final List<AuditLog> recordedAuditLogs = new CopyOnWriteArrayList<>();

    private final AtomicLong submissionIdSeq = new AtomicLong(1000L);
    private final AtomicLong fileIdSeq = new AtomicLong(5000L);
    private final AtomicLong revisionIdSeq = new AtomicLong(8000L);
    private final Map<ClassMemberId, ReentrantLock> memberRowLocks = new ConcurrentHashMap<>();
    private final ThreadLocal<List<ReentrantLock>> txHeldRowLocks = ThreadLocal.withInitial(ArrayList::new);
    private volatile User activeCaller;

    private User teacher;
    private User studentA;
    private User studentB;
    private Classroom classroom;
    private Assignment assignment1;
    private Assignment assignment2;

    @BeforeEach
    void setUp() throws Exception {
        assignmentRepository = Mockito.mock(AssignmentRepository.class);
        allowedExtensionRepository = Mockito.mock(AssignmentAllowedExtensionRepository.class);
        classroomRepository = Mockito.mock(ClassroomRepository.class);
        classMemberRepository = Mockito.mock(ClassMemberRepository.class);
        submissionRepository = Mockito.mock(SubmissionRepository.class);
        submissionFileRepository = Mockito.mock(SubmissionFileRepository.class);
        revisionRequestRepository = Mockito.mock(RevisionRequestRepository.class);
        gradeRepository = Mockito.mock(GradeRepository.class);
        userRepository = Mockito.mock(UserRepository.class);
        auditLogRepository = Mockito.mock(AuditLogRepository.class);
        currentUserProvider = Mockito.mock(CurrentUserProvider.class);

        users.clear();
        classrooms.clear();
        classMembers.clear();
        assignments.clear();
        submissions.clear();
        submissionFiles.clear();
        revisionRequests.clear();
        gradesBySubmissionId.clear();
        recordedAuditLogs.clear();
        memberRowLocks.clear();

        mutableClock = new MutableClock(BASE_TIME, ZoneOffset.UTC);

        AppProperties appProperties = new AppProperties(
                new AppProperties.Discovery(false, 8081, "", "DISCOVER_ASSIGNMENT_LAN"),
                new AppProperties.Storage(
                        tempDir.toString(),
                        1024L, // 1 KiB threshold de test khong phu thuoc o dia may chay CI
                        5,
                        52_428_800L,
                        List.of(
                                "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
                                "txt", "md", "csv", "zip", "java", "py", "c", "cpp", "sql", "png", "jpg"
                        )
                )
        );

        TikaFileValidator tikaValidator = new TikaFileValidator(appProperties);
        storageService = new StorageService(appProperties, tikaValidator);
        HttpDownloadHelper downloadHelper = new HttpDownloadHelper();
        AuditService auditService = new AuditService(auditLogRepository);

        wireInMemoryRepositories();

        submissionTxService = new SubmissionTxService(
                assignmentRepository,
                classroomRepository,
                classMemberRepository,
                submissionRepository,
                submissionFileRepository,
                revisionRequestRepository,
                gradeRepository,
                storageService,
                mutableClock
        ) {
            @Override
            public TxCommitResult commitStagedSubmission(
                    Long assignmentId,
                    Long studentId,
                    String normalizedClientRequestId,
                    List<StagedFile> stagedFiles
            ) {
                try {
                    return super.commitStagedSubmission(
                            assignmentId,
                            studentId,
                            normalizedClientRequestId,
                            stagedFiles
                    );
                } finally {
                    List<ReentrantLock> held = txHeldRowLocks.get();
                    for (int i = held.size() - 1; i >= 0; i--) {
                        held.get(i).unlock();
                    }
                    held.clear();
                    txHeldRowLocks.remove();
                }
            }
        };

        submissionService = new SubmissionService(
                assignmentRepository,
                allowedExtensionRepository,
                classroomRepository,
                classMemberRepository,
                submissionRepository,
                submissionFileRepository,
                revisionRequestRepository,
                gradeRepository,
                userRepository,
                storageService,
                downloadHelper,
                submissionTxService,
                currentUserProvider,
                auditService,
                appProperties,
                mutableClock
        );

        SubmissionController controller = new SubmissionController(submissionService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        seedBaselineEntities();
    }

    @Test
    void tc05_validThreeFileSubmission_savesAttemptOneDueAtSnapshotAndExactSha256() throws Exception {
        activeCaller = studentA;

        byte[] pdfBytes = ("%PDF-1.4\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF\n")
                .getBytes(StandardCharsets.US_ASCII);
        byte[] javaBytes = ("package lan;\npublic class Probe { public static void main(String[] a) {} }\n")
                .getBytes(StandardCharsets.UTF_8);
        byte[] mdBytes = ("# Báo cáo mạng LAN\n- Băng thông đạt 940 Mbps\n")
                .getBytes(StandardCharsets.UTF_8);

        MockMultipartFile file1 = new MockMultipartFile("files", "BaoCao.pdf", "application/pdf", pdfBytes);
        MockMultipartFile file2 = new MockMultipartFile("files", "Probe.java", "text/plain", javaBytes);
        MockMultipartFile file3 = new MockMultipartFile("files", "README.md", "text/markdown", mdBytes);

        String reqId = UUID.randomUUID().toString();

        mockMvc.perform(multipart("/api/v1/assignments/{id}/submissions", assignment1.getAssignmentId())
                        .file(file1)
                        .file(file2)
                        .file(file3)
                        .param("clientRequestId", reqId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.attemptNo").value(1))
                .andExpect(jsonPath("$.assignmentId").value(assignment1.getAssignmentId()))
                .andExpect(jsonPath("$.studentId").value(studentA.getUserId()))
                .andExpect(jsonPath("$.dueAtSnapshot").value(assignment1.getDueAt().toString()))
                .andExpect(jsonPath("$.isLate").value(false))
                .andExpect(jsonPath("$.wasRevision").value(false))
                .andExpect(jsonPath("$.clientRequestId").value(reqId))
                .andExpect(jsonPath("$.files.length()").value(3))
                .andExpect(jsonPath("$.files[0].sha256").value(sha256Hex(pdfBytes)))
                .andExpect(jsonPath("$.files[1].sha256").value(sha256Hex(javaBytes)))
                .andExpect(jsonPath("$.files[2].sha256").value(sha256Hex(mdBytes)));

        // Xac nhan data/tmp rong (da ATOMIC_MOVE het sang data/storage) va co 3 tep trong data/storage
        assertThat(countRegularFiles(storageService.getTmpDir())).isZero();
        assertThat(countRegularFiles(storageService.getStorageDir())).isEqualTo(3);
        assertThat(recordedAuditLogs).anyMatch(l -> AuditService.ACTION_SUBMIT.equals(l.getAction()));
    }

    @Test
    void tc06_idempotentRetryWithSameClientRequestId_returns200SameSubmission_and409OnDifferentAssignment() throws Exception {
        activeCaller = studentA;
        String sharedUuid = UUID.randomUUID().toString();
        MockMultipartFile file = validTextPart("solution.java", "public class Solution {}\n");

        // Lan 1: 201 Created (AttemptNo = 1)
        MvcResult first = mockMvc.perform(multipart("/api/v1/assignments/{id}/submissions", assignment1.getAssignmentId())
                        .file(file)
                        .param("clientRequestId", sharedUuid))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.attemptNo").value(1))
                .andReturn();

        // Retry cung clientRequestId + cung assignmentId -> 200 OK, khong tang AttemptNo, khong ghi them tep
        MvcResult replay = mockMvc.perform(multipart("/api/v1/assignments/{id}/submissions", assignment1.getAssignmentId())
                        .file(file)
                        .param("clientRequestId", sharedUuid.toUpperCase()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attemptNo").value(1))
                .andReturn();

        assertThat(submissions).hasSize(1);
        assertThat(countRegularFiles(storageService.getStorageDir())).isEqualTo(1);
        assertThat(first.getResponse().getContentAsString()).isEqualTo(replay.getResponse().getContentAsString());

        // Cung clientRequestId nhung gui sang assignment2 -> 409 Conflict
        mockMvc.perform(multipart("/api/v1/assignments/{id}/submissions", assignment2.getAssignmentId())
                        .file(file)
                        .param("clientRequestId", sharedUuid))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("CLIENT_REQUEST_ID_CONFLICT"));
    }

    @Test
    void tc07_rejectsLockedAssignment423_expiredDeadline409_andDisguisedExe415LeavingZeroTempFiles() throws Exception {
        activeCaller = studentA;

        // 1. IsLocked = true -> 423 Locked
        assignment1.setIsLocked(Boolean.TRUE);
        mockMvc.perform(multipart("/api/v1/assignments/{id}/submissions", assignment1.getAssignmentId())
                        .file(validTextPart("note.txt", "hello"))
                        .param("clientRequestId", UUID.randomUUID().toString()))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.status").value(423))
                .andExpect(jsonPath("$.code").value("ASSIGNMENT_LOCKED"));
        assignment1.setIsLocked(Boolean.FALSE);

        // 2. Tep .exe (Windows MZ header) doi duoi thanh .pdf -> 415 UNSUPPORTED_MEDIA_TYPE, 0 tep rac
        byte[] fakePdfExeBytes = new byte[]{'M', 'Z', (byte) 0x90, 0x00, 0x03, 0x00, 0x00, 0x00, 0x04, 0x00};
        MockMultipartFile disguisedExe = new MockMultipartFile(
                "files",
                "BaoCao_GiaMao.pdf",
                "application/pdf",
                fakePdfExeBytes
        );

        mockMvc.perform(multipart("/api/v1/assignments/{id}/submissions", assignment1.getAssignmentId())
                        .file(validTextPart("valid.txt", "valid companion file\n"))
                        .file(disguisedExe)
                        .param("clientRequestId", UUID.randomUUID().toString()))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));

        assertThat(countRegularFiles(storageService.getTmpDir())).isZero();
        assertThat(countRegularFiles(storageService.getStorageDir())).isZero();
        assertThat(submissions).isEmpty();

        // 3. Qua han LateUntil -> 409 DEADLINE_EXCEEDED
        mutableClock.setInstant(assignment1.getLateUntil().plusSeconds(1));
        mockMvc.perform(multipart("/api/v1/assignments/{id}/submissions", assignment1.getAssignmentId())
                        .file(validTextPart("late.txt", "too late\n"))
                        .param("clientRequestId", UUID.randomUUID().toString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("DEADLINE_EXCEEDED"));

        assertThat(countRegularFiles(storageService.getTmpDir())).isZero();
    }

    @Test
    void tc08_revisionRequestAllowsSubmissionAfterGeneralLateUntil_andLinksRevisionRequestId() throws Exception {
        // Thoi gian da vuot qua LateUntil chung cua assignment1
        Instant afterLateUntil = assignment1.getLateUntil().plus(Duration.ofHours(5));
        mutableClock.setInstant(afterLateUntil);

        // Giang vien tao RevisionRequest gia han them 24 gio cho studentA (chua nop bai truoc do)
        activeCaller = teacher;
        Instant customRevisionDue = afterLateUntil.plus(Duration.ofHours(24));

        MvcResult rrRes = mockMvc.perform(post(
                        "/api/v1/assignments/{aid}/students/{sid}/revision-requests",
                        assignment1.getAssignmentId(),
                        studentA.getUserId()
                )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dueAt\":\"" + customRevisionDue + "\",\"reason\":\"Gia hạn do sự cố mất điện phòng lab\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assignmentId").value(assignment1.getAssignmentId()))
                .andExpect(jsonPath("$.studentId").value(studentA.getUserId()))
                .andExpect(jsonPath("$.fulfilled").value(false))
                .andReturn();

        Long createdRrId = revisionRequests.keySet().iterator().next();
        assertThat(rrRes.getResponse().getContentAsString()).contains(String.valueOf(createdRrId));

        // StudentA nop bai trong thoi han RevisionRequest.dueAt -> thanh cong 201 Created, gan revisionRequestId!
        activeCaller = studentA;
        mockMvc.perform(multipart("/api/v1/assignments/{id}/submissions", assignment1.getAssignmentId())
                        .file(validTextPart("Resubmitted.java", "public class Resubmitted {}\n"))
                        .param("clientRequestId", UUID.randomUUID().toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.attemptNo").value(1))
                .andExpect(jsonPath("$.wasRevision").value(true))
                .andExpect(jsonPath("$.revisionRequestId").value(createdRrId))
                .andExpect(jsonPath("$.dueAtSnapshot").value(customRevisionDue.toString()))
                .andExpect(jsonPath("$.isLate").value(false));

        // RevisionRequest da duoc su dung (fulfilled) -> co nop lan nua sau LateUntil chung se bi tu choi 409!
        mockMvc.perform(multipart("/api/v1/assignments/{id}/submissions", assignment1.getAssignmentId())
                        .file(validTextPart("ExtraAttempt.java", "public class ExtraAttempt {}\n"))
                        .param("clientRequestId", UUID.randomUUID().toString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEADLINE_EXCEEDED"));
    }

    @Test
    void tc09_and_tc16_idorBlockedWith403AndAuditLog_whileOwnerAndTeacherSupportEtag304AndRange206() throws Exception {
        // Student B nop bai
        activeCaller = studentB;
        byte[] contentB = "Nội dung bài làm mật của Sinh viên B - Lập trình Socket TCP/UDP.\n"
                .getBytes(StandardCharsets.UTF_8);
        String expectedSha = sha256Hex(contentB);

        mockMvc.perform(multipart("/api/v1/assignments/{id}/submissions", assignment1.getAssignmentId())
                        .file(new MockMultipartFile("files", "BaiLam_SV_B.txt", "text/plain", contentB))
                        .param("clientRequestId", UUID.randomUUID().toString()))
                .andExpect(status().isCreated());

        Long studentBFileId = submissionFiles.keySet().iterator().next();

        // 1. Student A xem danh sach bai nop -> chi thay danh sach RONG cua chinh Student A (khong lo bai SV B)
        activeCaller = studentA;
        mockMvc.perform(get("/api/v1/assignments/{id}/submissions", assignment1.getAssignmentId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // 2. Student A co doan ID tep de tai bai cua Student B -> 403 Forbidden + ghi AuditLog ACCESS_DENIED!
        mockMvc.perform(get("/api/v1/submission-files/{fileId}/download", studentBFileId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        assertThat(recordedAuditLogs).anyMatch(log ->
                AuditService.ACTION_ACCESS_DENIED.equals(log.getAction())
                        && Objects.equals(log.getActorId(), studentA.getUserId())
                        && Objects.equals(log.getTargetId(), studentBFileId)
        );

        // 3. Student B tai bai cua chinh minh -> 200 OK kem ETag "<sha256>" va Accept-Ranges: bytes
        activeCaller = studentB;
        String strongEtag = "\"" + expectedSha + "\"";
        MvcResult fullDownload = mockMvc.perform(get("/api/v1/submission-files/{fileId}/download", studentBFileId))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, strongEtag))
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                .andReturn();
        assertThat(fullDownload.getResponse().getContentAsByteArray()).isEqualTo(contentB);

        // 4. Tai lai kem If-None-Match -> 304 Not Modified (0 byte payload)
        MvcResult cached304 = mockMvc.perform(get("/api/v1/submission-files/{fileId}/download", studentBFileId)
                        .header(HttpHeaders.IF_NONE_MATCH, strongEtag))
                .andExpect(status().isNotModified())
                .andReturn();
        assertThat(cached304.getResponse().getContentAsByteArray()).isEmpty();

        // 5. Giang vien phu trach lop tai tung phan Range: bytes=0-9 -> 206 Partial Content
        activeCaller = teacher;
        MvcResult partial206 = mockMvc.perform(get("/api/v1/submission-files/{fileId}/download", studentBFileId)
                        .header(HttpHeaders.RANGE, "bytes=0-9"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 0-9/" + contentB.length))
                .andReturn();
        byte[] expectedSlice = new byte[10];
        System.arraycopy(contentB, 0, expectedSlice, 0, 10);
        assertThat(partial206.getResponse().getContentAsByteArray()).isEqualTo(expectedSlice);
    }

    @Test
    void tc10_draftGradeHiddenFromStudentView_visibleToTeacherRoster_andVisibleToStudentWhenPublished() throws Exception {
        activeCaller = studentA;
        mockMvc.perform(multipart("/api/v1/assignments/{id}/submissions", assignment1.getAssignmentId())
                        .file(validTextPart("Main.java", "public class Main {}\n"))
                        .param("clientRequestId", UUID.randomUUID().toString()))
                .andExpect(status().isCreated());

        Long submissionId = submissions.keySet().iterator().next();

        // Giang vien cham nhap (DRAFT) 9.25 diem
        Grade grade = new Grade(submissionId, new BigDecimal("9.25"), "Code sạch, xử lý đóng socket tốt");
        grade.setGradeId(1L);
        grade.setStatus(GradeStatus.DRAFT);
        gradesBySubmissionId.put(submissionId, grade);

        // 1. Student A xem danh sach bai nop & /my-submissions -> grade PHAI la null (khong lo DRAFT!)
        mockMvc.perform(get("/api/v1/assignments/{id}/submissions", assignment1.getAssignmentId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].grade").isEmpty());

        mockMvc.perform(get("/api/v1/my-submissions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].grade").isEmpty());

        // 2. Teacher xem bang ca lop -> thay DRAFT grade cua Student A + thay Student B o trang thai NOT_SUBMITTED
        activeCaller = teacher;
        mockMvc.perform(get("/api/v1/assignments/{id}/submissions", assignment1.getAssignmentId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].studentCode").value("220001"))
                .andExpect(jsonPath("$[0].submissionStatus").value("SUBMITTED_ON_TIME"))
                .andExpect(jsonPath("$[0].latestSubmission.grade.status").value("DRAFT"))
                .andExpect(jsonPath("$[0].latestSubmission.grade.score").value(9.25))
                .andExpect(jsonPath("$[1].studentCode").value("220002"))
                .andExpect(jsonPath("$[1].submissionStatus").value("NOT_SUBMITTED"));

        // 3. Cong bo diem (PUBLISHED) -> Student A thay ngay diem 9.25!
        grade.setStatus(GradeStatus.PUBLISHED);
        grade.setPublishedAt(BASE_TIME.plusSeconds(300));

        activeCaller = studentA;
        mockMvc.perform(get("/api/v1/assignments/{id}/submissions", assignment1.getAssignmentId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].grade.status").value("PUBLISHED"))
                .andExpect(jsonPath("$[0].grade.score").value(9.25));
    }

    @Test
    void tc12_and_tc14_concurrentSubmissionsSerializedUnderRowLock_rollbackCleansMovedFiles_andRemovedOrArchivedBlocked()
            throws Exception {
        // 1. TC12: 2 luong dong thoi tu cung 1 SV voi cung ClientRequestId -> chi tao 1 ban nop (AttemptNo = 1)
        activeCaller = studentA;
        String concurrentUuid = UUID.randomUUID().toString();
        CountDownLatch startGate = new CountDownLatch(1);

        StagedFile staged1 = storageService.stageAndValidateStream(
                new java.io.ByteArrayInputStream("public class T1 {}\n".getBytes(StandardCharsets.UTF_8)),
                "T1.java",
                1024,
                null
        );
        StagedFile staged2 = storageService.stageAndValidateStream(
                new java.io.ByteArrayInputStream("public class T1 {}\n".getBytes(StandardCharsets.UTF_8)),
                "T1.java",
                1024,
                null
        );

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<SubmissionTxService.TxCommitResult> task1 = () -> {
                startGate.await();
                return submissionTxService.commitStagedSubmission(
                        assignment1.getAssignmentId(),
                        studentA.getUserId(),
                        concurrentUuid,
                        List.of(staged1)
                );
            };
            Callable<SubmissionTxService.TxCommitResult> task2 = () -> {
                startGate.await();
                return submissionTxService.commitStagedSubmission(
                        assignment1.getAssignmentId(),
                        studentA.getUserId(),
                        concurrentUuid,
                        List.of(staged2)
                );
            };

            Future<SubmissionTxService.TxCommitResult> f1 = pool.submit(task1);
            Future<SubmissionTxService.TxCommitResult> f2 = pool.submit(task2);
            startGate.countDown();

            SubmissionTxService.TxCommitResult r1 = f1.get(5, TimeUnit.SECONDS);
            SubmissionTxService.TxCommitResult r2 = f2.get(5, TimeUnit.SECONDS);

            assertThat(submissions).hasSize(1);
            assertThat(r1.idempotentReplay() ^ r2.idempotentReplay()).isTrue();
            assertThat(r1.submission().attemptNo()).isEqualTo(1);
            assertThat(r2.submission().attemptNo()).isEqualTo(1);
            assertThat(countRegularFiles(storageService.getTmpDir())).isZero();
            assertThat(countRegularFiles(storageService.getStorageDir())).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        // 2. Rollback an toan khi DB loi giua chung o Buoc 5 -> xoa ca tep vua ATOMIC_MOVE sang data/storage
        when(submissionFileRepository.save(any(SubmissionFile.class)))
                .thenThrow(new RuntimeException("Simulated DB failure after ATOMIC_MOVE"));

        assertThatThrownBy(() -> submissionService.submit(
                assignment1.getAssignmentId(),
                UUID.randomUUID().toString(),
                List.of(validTextPart("FailRollback.java", "public class FailRollback {}\n")),
                new MockHttpServletRequest()
        )).isInstanceOf(RuntimeException.class);
        // Mo phong DB transaction rollback cho Map in-memory (khong giu SubmissionId vua save truoc khi throw)
        submissions.entrySet().removeIf(e -> e.getValue().getAttemptNo() > 1);

        // Kho storage van chi con dung 1 tep cua lan thanh cong truoc, va kho tmp = 0 tep!
        assertThat(countRegularFiles(storageService.getTmpDir())).isZero();
        assertThat(countRegularFiles(storageService.getStorageDir())).isEqualTo(1);

        // Khoi phuc hanh vi save binh thuong cho submissionFileRepository
        when(submissionFileRepository.save(any(SubmissionFile.class))).thenAnswer(inv -> {
            SubmissionFile sf = inv.getArgument(0);
            if (sf.getSubmissionFileId() == null) {
                sf.setSubmissionFileId(fileIdSeq.incrementAndGet());
            }
            submissionFiles.put(sf.getSubmissionFileId(), sf);
            return sf;
        });

        // 3. TC14: Loai SV khoi lop (REMOVED) -> chan nop moi (403), nhung van giu lich su bai da nop!
        ClassMember memberA = classMembers.get(new ClassMemberId(classroom.getClassId(), studentA.getUserId()));
        memberA.setStatus(MemberStatus.REMOVED);

        mockMvc.perform(multipart("/api/v1/assignments/{id}/submissions", assignment1.getAssignmentId())
                        .file(validTextPart("Blocked.java", "public class Blocked {}\n"))
                        .param("clientRequestId", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CLASS_MEMBERSHIP_INACTIVE"));

        mockMvc.perform(get("/api/v1/assignments/{id}/submissions", assignment1.getAssignmentId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].attemptNo").value(1));

        // 4. TC14: Lop ARCHIVED -> chan nop moi voi 409 CLASS_ARCHIVED
        memberA.setStatus(MemberStatus.ACTIVE);
        classroom.setStatus(ClassStatus.ARCHIVED);

        mockMvc.perform(multipart("/api/v1/assignments/{id}/submissions", assignment1.getAssignmentId())
                        .file(validTextPart("ArchivedClass.java", "public class ArchivedClass {}\n"))
                        .param("clientRequestId", UUID.randomUUID().toString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLASS_ARCHIVED"));
    }

    private void seedBaselineEntities() {
        teacher = new User("gv.nguyen", "hash", "ThS. Nguyễn Minh Quang", UserRole.TEACHER, null, "gv@lan.local");
        teacher.setUserId(2L);
        users.put(2L, teacher);

        studentA = new User("sv220001", "hash", "Trần Thanh Hiệp", UserRole.STUDENT, "220001", "a@lan.local");
        studentA.setUserId(3L);
        users.put(3L, studentA);

        studentB = new User("sv220002", "hash", "Nguyễn Minh An", UserRole.STUDENT, "220002", "b@lan.local");
        studentB.setUserId(4L);
        users.put(4L, studentB);

        classroom = new Classroom(teacher.getUserId(), 1L, "Lập trình Mạng - N01", "Lớp LAN", "NET2026A");
        classroom.setClassId(10L);
        classroom.setStatus(ClassStatus.ACTIVE);
        classrooms.put(10L, classroom);

        ClassMember cmA = new ClassMember(10L, studentA.getUserId());
        cmA.setStatus(MemberStatus.ACTIVE);
        classMembers.put(cmA.getId(), cmA);

        ClassMember cmB = new ClassMember(10L, studentB.getUserId());
        cmB.setStatus(MemberStatus.ACTIVE);
        classMembers.put(cmB.getId(), cmB);

        assignment1 = new Assignment(
                10L,
                "Bài tập 1: Socket TCP & UDP",
                "Cài đặt client-server qua LAN",
                BASE_TIME.plus(Duration.ofHours(2)),
                BASE_TIME.plus(Duration.ofHours(4))
        );
        assignment1.setAssignmentId(100L);
        assignment1.setStatus(AssignmentStatus.PUBLISHED);
        assignment1.setIsLocked(Boolean.FALSE);
        assignments.put(100L, assignment1);

        assignment2 = new Assignment(
                10L,
                "Bài tập 2: HTTP Range & ETag",
                "Kiểm chứng RFC 9110",
                BASE_TIME.plus(Duration.ofHours(6)),
                null
        );
        assignment2.setAssignmentId(101L);
        assignment2.setStatus(AssignmentStatus.PUBLISHED);
        assignment2.setIsLocked(Boolean.FALSE);
        assignments.put(101L, assignment2);
    }

    @SuppressWarnings("unchecked")
    private void wireInMemoryRepositories() {
        when(currentUserProvider.getCurrentUser()).thenAnswer(inv -> activeCaller);
        when(currentUserProvider.getCurrentUserId()).thenAnswer(inv -> activeCaller.getUserId());
        when(currentUserProvider.getCurrentRole()).thenAnswer(inv -> activeCaller.getRole());

        when(auditLogRepository.save(any(AuditLog.class))).thenAnswer(inv -> {
            AuditLog log = inv.getArgument(0);
            recordedAuditLogs.add(log);
            return log;
        });

        when(userRepository.findById(any(Long.class)))
                .thenAnswer(inv -> Optional.ofNullable(users.get(inv.<Long>getArgument(0))));
        when(userRepository.findAllById(any(Iterable.class))).thenAnswer(inv -> {
            Iterable<Long> ids = inv.getArgument(0);
            List<User> list = new ArrayList<>();
            for (Long id : ids) {
                User u = users.get(id);
                if (u != null) {
                    list.add(u);
                }
            }
            return list;
        });

        when(classroomRepository.findById(any(Long.class)))
                .thenAnswer(inv -> Optional.ofNullable(classrooms.get(inv.<Long>getArgument(0))));

        when(classMemberRepository.findByIdClassIdAndIdStudentId(any(Long.class), any(Long.class)))
                .thenAnswer(inv -> Optional.ofNullable(classMembers.get(
                        new ClassMemberId(inv.getArgument(0), inv.getArgument(1))
                )));

        // Mo phong khoa dong SELECT ... FOR UPDATE cua InnoDB: giu khoa den het commitStagedSubmission
        when(classMemberRepository.findForUpdate(any(Long.class), any(Long.class)))
                .thenAnswer(inv -> {
                    ClassMemberId key = new ClassMemberId(inv.getArgument(0), inv.getArgument(1));
                    ReentrantLock lock = memberRowLocks.computeIfAbsent(key, k -> new ReentrantLock());
                    lock.lock();
                    txHeldRowLocks.get().add(lock);
                    return Optional.ofNullable(classMembers.get(key));
                });

        when(classMemberRepository.findByIdClassIdAndStatus(any(Long.class), any(MemberStatus.class)))
                .thenAnswer(inv -> {
                    Long cid = inv.getArgument(0);
                    MemberStatus st = inv.getArgument(1);
                    return classMembers.values().stream()
                            .filter(cm -> Objects.equals(cm.getId().getClassId(), cid) && cm.getStatus() == st)
                            .toList();
                });

        when(classMemberRepository.findByIdStudentIdAndStatus(any(Long.class), any(MemberStatus.class)))
                .thenAnswer(inv -> {
                    Long sid = inv.getArgument(0);
                    MemberStatus st = inv.getArgument(1);
                    return classMembers.values().stream()
                            .filter(cm -> Objects.equals(cm.getId().getStudentId(), sid) && cm.getStatus() == st)
                            .toList();
                });

        when(assignmentRepository.findById(any(Long.class)))
                .thenAnswer(inv -> Optional.ofNullable(assignments.get(inv.<Long>getArgument(0))));
        when(assignmentRepository.findByClassIdOrderByDueAtDesc(any(Long.class)))
                .thenAnswer(inv -> {
                    Long cid = inv.getArgument(0);
                    return assignments.values().stream()
                            .filter(a -> Objects.equals(a.getClassId(), cid))
                            .sorted(Comparator.comparing(Assignment::getDueAt).reversed())
                            .toList();
                });

        when(allowedExtensionRepository.findByIdAssignmentId(any(Long.class))).thenReturn(List.of());

        // Dong bo hoa truy van & luu Submission de kiem chung race-condition thread-safe
        Object submissionMonitor = new Object();

        when(submissionRepository.save(any(Submission.class))).thenAnswer(inv -> {
            synchronized (submissionMonitor) {
                Submission sub = inv.getArgument(0);
                // Mo phong rang buoc UK (StudentId, ClientRequestId) trong MySQL
                boolean duplicateReq = submissions.values().stream().anyMatch(existing ->
                        !Objects.equals(existing.getSubmissionId(), sub.getSubmissionId())
                                && Objects.equals(existing.getStudentId(), sub.getStudentId())
                                && Objects.equals(existing.getClientRequestId(), sub.getClientRequestId())
                );
                if (duplicateReq) {
                    throw new IllegalStateException("Duplicate UK (StudentId, ClientRequestId)");
                }
                if (sub.getSubmissionId() == null) {
                    sub.setSubmissionId(submissionIdSeq.incrementAndGet());
                }
                submissions.put(sub.getSubmissionId(), sub);
                return sub;
            }
        });

        when(submissionRepository.findById(any(Long.class)))
                .thenAnswer(inv -> Optional.ofNullable(submissions.get(inv.<Long>getArgument(0))));

        when(submissionRepository.findByStudentIdAndClientRequestId(any(Long.class), any(String.class)))
                .thenAnswer(inv -> {
                    synchronized (submissionMonitor) {
                        Long sid = inv.getArgument(0);
                        String reqId = inv.getArgument(1);
                        return submissions.values().stream()
                                .filter(s -> Objects.equals(s.getStudentId(), sid)
                                        && Objects.equals(s.getClientRequestId(), reqId))
                                .findFirst();
                    }
                });

        when(submissionRepository.findByAssignmentIdAndStudentIdOrderByAttemptNoDesc(any(Long.class), any(Long.class)))
                .thenAnswer(inv -> {
                    Long aid = inv.getArgument(0);
                    Long sid = inv.getArgument(1);
                    return submissions.values().stream()
                            .filter(s -> Objects.equals(s.getAssignmentId(), aid)
                                    && Objects.equals(s.getStudentId(), sid))
                            .sorted(Comparator.comparing(Submission::getAttemptNo).reversed())
                            .toList();
                });

        when(submissionRepository.findByAssignmentIdOrderByStudentIdAscAttemptNoDesc(any(Long.class)))
                .thenAnswer(inv -> {
                    Long aid = inv.getArgument(0);
                    return submissions.values().stream()
                            .filter(s -> Objects.equals(s.getAssignmentId(), aid))
                            .sorted(Comparator.comparing(Submission::getStudentId)
                                    .thenComparing(Submission::getAttemptNo, Comparator.reverseOrder()))
                            .toList();
                });

        when(submissionRepository.findMaxAttemptNo(any(Long.class), any(Long.class)))
                .thenAnswer(inv -> {
                    synchronized (submissionMonitor) {
                        Long aid = inv.getArgument(0);
                        Long sid = inv.getArgument(1);
                        return submissions.values().stream()
                                .filter(s -> Objects.equals(s.getAssignmentId(), aid)
                                        && Objects.equals(s.getStudentId(), sid))
                                .mapToInt(Submission::getAttemptNo)
                                .max()
                                .orElse(0);
                    }
                });

        when(submissionFileRepository.save(any(SubmissionFile.class))).thenAnswer(inv -> {
            SubmissionFile sf = inv.getArgument(0);
            if (sf.getSubmissionFileId() == null) {
                sf.setSubmissionFileId(fileIdSeq.incrementAndGet());
            }
            submissionFiles.put(sf.getSubmissionFileId(), sf);
            return sf;
        });

        when(submissionFileRepository.findById(any(Long.class)))
                .thenAnswer(inv -> Optional.ofNullable(submissionFiles.get(inv.<Long>getArgument(0))));

        when(submissionFileRepository.findBySubmissionIdOrderByCreatedAtAsc(any(Long.class)))
                .thenAnswer(inv -> {
                    Long subId = inv.getArgument(0);
                    return submissionFiles.values().stream()
                            .filter(sf -> Objects.equals(sf.getSubmissionId(), subId))
                            .sorted(Comparator.comparing(SubmissionFile::getSubmissionFileId))
                            .toList();
                });

        when(submissionFileRepository.findBySubmissionIdIn(any(List.class)))
                .thenAnswer(inv -> {
                    List<Long> subIds = inv.getArgument(0);
                    return submissionFiles.values().stream()
                            .filter(sf -> subIds.contains(sf.getSubmissionId()))
                            .toList();
                });

        when(revisionRequestRepository.save(any(RevisionRequest.class))).thenAnswer(inv -> {
            RevisionRequest rr = inv.getArgument(0);
            if (rr.getRevisionRequestId() == null) {
                rr.setRevisionRequestId(revisionIdSeq.incrementAndGet());
            }
            revisionRequests.put(rr.getRevisionRequestId(), rr);
            return rr;
        });

        when(revisionRequestRepository.findByAssignmentIdAndStudentIdOrderByDueAtDesc(any(Long.class), any(Long.class)))
                .thenAnswer(inv -> {
                    Long aid = inv.getArgument(0);
                    Long sid = inv.getArgument(1);
                    return revisionRequests.values().stream()
                            .filter(rr -> Objects.equals(rr.getAssignmentId(), aid)
                                    && Objects.equals(rr.getStudentId(), sid))
                            .sorted(Comparator.comparing(RevisionRequest::getDueAt).reversed())
                            .toList();
                });

        when(gradeRepository.findBySubmissionId(any(Long.class)))
                .thenAnswer(inv -> Optional.ofNullable(gradesBySubmissionId.get(inv.<Long>getArgument(0))));

        when(gradeRepository.findBySubmissionIdIn(any(List.class)))
                .thenAnswer(inv -> {
                    List<Long> subIds = inv.getArgument(0);
                    return subIds.stream()
                            .map(gradesBySubmissionId::get)
                            .filter(Objects::nonNull)
                            .toList();
                });
    }

    private static MockMultipartFile validTextPart(String filename, String content) {
        return new MockMultipartFile(
                "files",
                filename,
                "text/plain",
                content.getBytes(StandardCharsets.UTF_8)
        );
    }

    private static String sha256Hex(byte[] bytes) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(bytes));
    }

    private static long countRegularFiles(Path dir) throws Exception {
        if (!Files.isDirectory(dir)) {
            return 0L;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile).count();
        }
    }

    static final class MutableClock extends Clock {

        private Instant currentInstant;
        private final ZoneId zone;

        MutableClock(Instant initialInstant, ZoneId zone) {
            this.currentInstant = initialInstant;
            this.zone = zone;
        }

        void setInstant(Instant instant) {
            this.currentInstant = instant;
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(currentInstant, zone);
        }

        @Override
        public Instant instant() {
            return currentInstant;
        }
    }
}
