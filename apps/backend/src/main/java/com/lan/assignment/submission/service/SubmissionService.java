package com.lan.assignment.submission.service;

import com.lan.assignment.assignment.entity.Assignment;
import com.lan.assignment.assignment.entity.AssignmentAllowedExtension;
import com.lan.assignment.assignment.entity.AssignmentStatus;
import com.lan.assignment.assignment.repository.AssignmentAllowedExtensionRepository;
import com.lan.assignment.assignment.repository.AssignmentRepository;
import com.lan.assignment.audit.service.AuditService;
import com.lan.assignment.auth.security.CurrentUserProvider;
import com.lan.assignment.classroom.entity.ClassMember;
import com.lan.assignment.classroom.entity.ClassStatus;
import com.lan.assignment.classroom.entity.Classroom;
import com.lan.assignment.classroom.entity.MemberStatus;
import com.lan.assignment.classroom.repository.ClassMemberRepository;
import com.lan.assignment.classroom.repository.ClassroomRepository;
import com.lan.assignment.common.config.AppProperties;
import com.lan.assignment.common.error.ApiException;
import com.lan.assignment.common.network.HttpDownloadHelper;
import com.lan.assignment.common.storage.StagedFile;
import com.lan.assignment.common.storage.StorageService;
import com.lan.assignment.grading.entity.Grade;
import com.lan.assignment.grading.repository.GradeRepository;
import com.lan.assignment.submission.dto.ClassStudentSubmissionRowDto;
import com.lan.assignment.submission.dto.CreateRevisionRequestDto;
import com.lan.assignment.submission.dto.RevisionRequestDto;
import com.lan.assignment.submission.dto.SubmissionDto;
import com.lan.assignment.submission.entity.RevisionRequest;
import com.lan.assignment.submission.entity.Submission;
import com.lan.assignment.submission.entity.SubmissionFile;
import com.lan.assignment.submission.repository.RevisionRequestRepository;
import com.lan.assignment.submission.repository.SubmissionFileRepository;
import com.lan.assignment.submission.repository.SubmissionRepository;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import com.lan.assignment.user.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Dieu phoi quy trinh nop bai 6 buoc tach pha I/O mang khoi DB pool (FC-04.01..FC-04.03):
 * - Buoc 1: Pre-check nhanh & idempotency ClientRequestId (khong mo transaction)
 * - Buoc 2 & 3: Stream 1..5 tep vao data/tmp (64 KiB + SHA-256 1 luot) + Tika Metadata (khong giu DB conn)
 * - Buoc 4 & 5: Uy quyen sang SubmissionTxService (@Transactional ngan + SELECT FOR UPDATE + ATOMIC_MOVE)
 * - Buoc 6: Ghi AuditLogs (SUBMIT) va tra ket qua
 */
@Service
public class SubmissionService {

    public static final String ACTION_REVISION_REQUESTED = "REVISION_REQUESTED";

    private static final int DEFAULT_MAX_FILES_PER_SUBMISSION = 5;
    private static final String TARGET_SUBMISSION = "SUBMISSION";
    private static final String TARGET_SUBMISSION_FILE = "SUBMISSION_FILE";
    private static final String TARGET_ASSIGNMENT = "ASSIGNMENT";
    private static final String TARGET_REVISION_REQUEST = "REVISION_REQUEST";

    private final AssignmentRepository assignmentRepository;
    private final AssignmentAllowedExtensionRepository allowedExtensionRepository;
    private final ClassroomRepository classroomRepository;
    private final ClassMemberRepository classMemberRepository;
    private final SubmissionRepository submissionRepository;
    private final SubmissionFileRepository submissionFileRepository;
    private final RevisionRequestRepository revisionRequestRepository;
    private final GradeRepository gradeRepository;
    private final UserRepository userRepository;
    private final StorageService storageService;
    private final HttpDownloadHelper httpDownloadHelper;
    private final SubmissionTxService submissionTxService;
    private final CurrentUserProvider currentUserProvider;
    private final AuditService auditService;
    private final AppProperties appProperties;
    private final Clock clock;

    @Autowired
    public SubmissionService(
            AssignmentRepository assignmentRepository,
            AssignmentAllowedExtensionRepository allowedExtensionRepository,
            ClassroomRepository classroomRepository,
            ClassMemberRepository classMemberRepository,
            SubmissionRepository submissionRepository,
            SubmissionFileRepository submissionFileRepository,
            RevisionRequestRepository revisionRequestRepository,
            GradeRepository gradeRepository,
            UserRepository userRepository,
            StorageService storageService,
            HttpDownloadHelper httpDownloadHelper,
            SubmissionTxService submissionTxService,
            CurrentUserProvider currentUserProvider,
            AuditService auditService,
            AppProperties appProperties
    ) {
        this(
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
                httpDownloadHelper,
                submissionTxService,
                currentUserProvider,
                auditService,
                appProperties,
                Clock.systemUTC()
        );
    }

    public SubmissionService(
            AssignmentRepository assignmentRepository,
            AssignmentAllowedExtensionRepository allowedExtensionRepository,
            ClassroomRepository classroomRepository,
            ClassMemberRepository classMemberRepository,
            SubmissionRepository submissionRepository,
            SubmissionFileRepository submissionFileRepository,
            RevisionRequestRepository revisionRequestRepository,
            GradeRepository gradeRepository,
            UserRepository userRepository,
            StorageService storageService,
            HttpDownloadHelper httpDownloadHelper,
            SubmissionTxService submissionTxService,
            CurrentUserProvider currentUserProvider,
            AuditService auditService,
            AppProperties appProperties,
            Clock clock
    ) {
        this.assignmentRepository = assignmentRepository;
        this.allowedExtensionRepository = allowedExtensionRepository;
        this.classroomRepository = classroomRepository;
        this.classMemberRepository = classMemberRepository;
        this.submissionRepository = submissionRepository;
        this.submissionFileRepository = submissionFileRepository;
        this.revisionRequestRepository = revisionRequestRepository;
        this.gradeRepository = gradeRepository;
        this.userRepository = userRepository;
        this.storageService = storageService;
        this.httpDownloadHelper = httpDownloadHelper;
        this.submissionTxService = submissionTxService;
        this.currentUserProvider = currentUserProvider;
        this.auditService = auditService;
        this.appProperties = appProperties;
        this.clock = clock;
    }

    /**
     * Khong danh dau @Transactional o day de toan bo pha doc stream mang (Buoc 2) va Tika (Buoc 3)
     * khong bao gio giu ket noi HikariCP.
     */
    public SubmissionTxService.TxCommitResult submit(
            Long assignmentId,
            String rawClientRequestId,
            List<MultipartFile> files,
            HttpServletRequest request
    ) {
        // === BUOC 1: Pre-check nhanh (khong mo transaction) ===
        User currentUser = currentUserProvider.getCurrentUser();
        if (currentUser.getRole() != UserRole.STUDENT) {
            auditService.logAccessDenied(
                    currentUser.getUserId(),
                    TARGET_ASSIGNMENT,
                    assignmentId,
                    request,
                    "Chỉ tài khoản STUDENT mới được nộp bài (role=" + currentUser.getRole() + ")"
            );
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "ACCESS_DENIED",
                    "Chỉ tài khoản sinh viên mới được phép nộp bài."
            );
        }
        Long studentId = currentUser.getUserId();

        String normalizedClientRequestId = parseAndNormalizeClientRequestId(rawClientRequestId);

        // Pre-check idempotency ClientRequestId (0 disk I/O khi retry)
        Optional<Submission> existingOpt =
                submissionRepository.findByStudentIdAndClientRequestId(studentId, normalizedClientRequestId);
        if (existingOpt.isPresent()) {
            return submissionTxService.resolveExistingSubmissionOrThrow(existingOpt.get(), assignmentId);
        }

        Assignment assignment = loadAssignmentOrThrow(assignmentId);
        Classroom classroom = loadClassroomOrThrow(assignment.getClassId());

        if (classroom.getStatus() != ClassStatus.ACTIVE) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "CLASS_ARCHIVED",
                    "Lớp học đã được lưu trữ, không thể nộp bài mới."
            );
        }

        Optional<ClassMember> memberOpt =
                classMemberRepository.findByIdClassIdAndIdStudentId(classroom.getClassId(), studentId);
        if (memberOpt.isEmpty() || memberOpt.get().getStatus() != MemberStatus.ACTIVE) {
            auditService.logAccessDenied(
                    studentId,
                    TARGET_ASSIGNMENT,
                    assignmentId,
                    request,
                    "Sinh viên không thuộc lớp hoặc đã bị loại khỏi lớp (classId=" + classroom.getClassId() + ")"
            );
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "CLASS_MEMBERSHIP_INACTIVE",
                    "Bạn không phải thành viên đang hoạt động của lớp học này."
            );
        }

        if (assignment.getStatus() != AssignmentStatus.PUBLISHED) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "ASSIGNMENT_NOT_PUBLISHED",
                    "Bài tập chưa được công bố hoặc đã lưu trữ, không thể nộp bài."
            );
        }

        if (Boolean.TRUE.equals(assignment.getIsLocked())) {
            throw new ApiException(
                    HttpStatus.LOCKED,
                    "ASSIGNMENT_LOCKED",
                    "Bài tập đang bị giảng viên khóa nhận bài."
            );
        }

        Instant now = clock.instant();
        submissionTxService.resolveDeadlineOrThrow(assignment, studentId, now);

        int maxFiles = resolveMaxFilesPerSubmission();
        if (files == null || files.isEmpty() || files.size() > maxFiles) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_FILE_COUNT",
                    "Số lượng tệp mỗi lần nộp phải từ 1 đến " + maxFiles + " tệp."
            );
        }

        storageService.ensureSufficientDiskSpace();

        // === BUOC 2 & 3: Stream vao data/tmp (64 KiB + SHA-256 1 luot) + Tika Metadata (0 DB connection) ===
        List<String> customAllowedExtensions = allowedExtensionRepository.findByIdAssignmentId(assignmentId).stream()
                .map(AssignmentAllowedExtension::getId)
                .filter(Objects::nonNull)
                .map(id -> id.getExtension())
                .filter(Objects::nonNull)
                .toList();

        List<StagedFile> stagedFiles =
                storageService.stageAndValidateMultipartFiles(files, customAllowedExtensions);

        // === BUOC 4 & 5: Transaction ngan qua SubmissionTxService AOP proxy + ATOMIC_MOVE ===
        SubmissionTxService.TxCommitResult commitResult;
        try {
            commitResult = submissionTxService.commitStagedSubmission(
                    assignmentId,
                    studentId,
                    normalizedClientRequestId,
                    stagedFiles
            );
        } catch (ApiException ex) {
            if (ex.getStatus() == HttpStatus.FORBIDDEN) {
                auditService.logAccessDenied(
                        studentId,
                        TARGET_ASSIGNMENT,
                        assignmentId,
                        request,
                        "Từ chối nộp bài ở pha commit: " + ex.getCode()
                );
            }
            throw ex;
        }

        // === BUOC 6: Ghi AuditLog (SUBMIT) ===
        if (!commitResult.idempotentReplay()) {
            SubmissionDto dto = commitResult.submission();
            auditService.log(
                    studentId,
                    AuditService.ACTION_SUBMIT,
                    TARGET_SUBMISSION,
                    dto.submissionId(),
                    request,
                    "AssignmentId=" + assignmentId
                            + ", AttemptNo=" + dto.attemptNo()
                            + ", files=" + dto.files().size()
                            + ", totalBytes=" + commitResult.totalBytes()
            );
        }
        return commitResult;
    }

    @Transactional(readOnly = true)
    public List<?> listSubmissionsForAssignment(Long assignmentId, HttpServletRequest request) {
        User currentUser = currentUserProvider.getCurrentUser();
        Assignment assignment = loadAssignmentOrThrow(assignmentId);
        Classroom classroom = loadClassroomOrThrow(assignment.getClassId());

        if (currentUser.getRole() == UserRole.STUDENT) {
            Optional<ClassMember> memberOpt = classMemberRepository
                    .findByIdClassIdAndIdStudentId(classroom.getClassId(), currentUser.getUserId());
            if (memberOpt.isEmpty() || assignment.getStatus() == AssignmentStatus.DRAFT) {
                auditService.logAccessDenied(
                        currentUser.getUserId(),
                        TARGET_ASSIGNMENT,
                        assignmentId,
                        request,
                        "Sinh viên không có quyền xem danh sách bài nộp của bài tập " + assignmentId
                );
                throw new ApiException(
                        HttpStatus.FORBIDDEN,
                        "ACCESS_DENIED",
                        "Bạn không có quyền truy cập bài tập này."
                );
            }

            // Chong IDOR (TC09): chi tra bai nop cua chinh currentUser, an diem DRAFT (TC10)
            List<Submission> ownSubmissions = submissionRepository
                    .findByAssignmentIdAndStudentIdOrderByAttemptNoDesc(assignmentId, currentUser.getUserId());
            return mapSubmissionsToDtos(ownSubmissions, false);
        }

        if (currentUser.getRole() == UserRole.TEACHER) {
            if (!Objects.equals(classroom.getTeacherId(), currentUser.getUserId())) {
                auditService.logAccessDenied(
                        currentUser.getUserId(),
                        TARGET_ASSIGNMENT,
                        assignmentId,
                        request,
                        "Giảng viên " + currentUser.getUserId() + " không sở hữu lớp " + classroom.getClassId()
                );
                throw new ApiException(
                        HttpStatus.FORBIDDEN,
                        "ACCESS_DENIED",
                        "Bạn không phải giảng viên phụ trách lớp học này."
                );
            }
            return buildClassRosterSubmissions(assignmentId, classroom.getClassId());
        }

        if (currentUser.getRole() == UserRole.ADMIN) {
            return buildClassRosterSubmissions(assignmentId, classroom.getClassId());
        }

        throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Bạn không có quyền thực hiện thao tác này.");
    }

    @Transactional(readOnly = true)
    public List<SubmissionDto> listMySubmissions(HttpServletRequest request) {
        User currentUser = currentUserProvider.getCurrentUser();
        if (currentUser.getRole() != UserRole.STUDENT) {
            auditService.logAccessDenied(
                    currentUser.getUserId(),
                    TARGET_SUBMISSION,
                    null,
                    request,
                    "Chỉ tài khoản STUDENT mới có danh sách bài nộp cá nhân"
            );
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "ACCESS_DENIED",
                    "Chỉ tài khoản sinh viên mới có thể xem danh sách bài nộp cá nhân."
            );
        }

        Long studentId = currentUser.getUserId();
        Set<Long> joinedClassIds = new LinkedHashSet<>();
        classMemberRepository.findByIdStudentIdAndStatus(studentId, MemberStatus.ACTIVE)
                .forEach(cm -> joinedClassIds.add(cm.getId().getClassId()));
        classMemberRepository.findByIdStudentIdAndStatus(studentId, MemberStatus.REMOVED)
                .forEach(cm -> joinedClassIds.add(cm.getId().getClassId()));

        List<Submission> latestPerAssignment = new ArrayList<>();
        for (Long classId : joinedClassIds) {
            List<Assignment> classAssignments = assignmentRepository.findByClassIdOrderByDueAtDesc(classId);
            for (Assignment assignment : classAssignments) {
                if (assignment.getStatus() == AssignmentStatus.DRAFT) {
                    continue;
                }
                List<Submission> attempts = submissionRepository
                        .findByAssignmentIdAndStudentIdOrderByAttemptNoDesc(assignment.getAssignmentId(), studentId);
                if (!attempts.isEmpty()) {
                    latestPerAssignment.add(attempts.get(0));
                }
            }
        }

        latestPerAssignment.sort(Comparator.comparing(
                Submission::getSubmittedAt,
                Comparator.nullsLast(Comparator.reverseOrder())
        ));
        return mapSubmissionsToDtos(latestPerAssignment, false);
    }

    @Transactional
    public RevisionRequestDto createRevisionRequest(
            Long assignmentId,
            Long studentId,
            CreateRevisionRequestDto dto,
            HttpServletRequest request
    ) {
        User currentUser = currentUserProvider.getCurrentUser();
        Assignment assignment = loadAssignmentOrThrow(assignmentId);
        Classroom classroom = loadClassroomOrThrow(assignment.getClassId());

        if (currentUser.getRole() != UserRole.TEACHER
                || !Objects.equals(classroom.getTeacherId(), currentUser.getUserId())) {
            auditService.logAccessDenied(
                    currentUser.getUserId(),
                    TARGET_ASSIGNMENT,
                    assignmentId,
                    request,
                    "Không có quyền tạo yêu cầu nộp lại cho bài tập " + assignmentId
            );
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "ACCESS_DENIED",
                    "Chỉ giảng viên phụ trách lớp học mới được tạo yêu cầu nộp lại."
            );
        }

        if (classroom.getStatus() != ClassStatus.ACTIVE) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "CLASS_ARCHIVED",
                    "Lớp học đã được lưu trữ, không thể tạo yêu cầu nộp lại."
            );
        }

        if (assignment.getStatus() != AssignmentStatus.PUBLISHED) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "ASSIGNMENT_NOT_PUBLISHED",
                    "Chỉ có thể tạo yêu cầu nộp lại cho bài tập đang mở (PUBLISHED)."
            );
        }

        User student = userRepository.findById(studentId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "STUDENT_NOT_FOUND",
                        "Không tìm thấy tài khoản sinh viên."
                ));
        if (student.getRole() != UserRole.STUDENT) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_STUDENT",
                    "Tài khoản được chọn không phải sinh viên."
            );
        }

        Optional<ClassMember> memberOpt =
                classMemberRepository.findByIdClassIdAndIdStudentId(classroom.getClassId(), studentId);
        if (memberOpt.isEmpty() || memberOpt.get().getStatus() != MemberStatus.ACTIVE) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "CLASS_MEMBERSHIP_INACTIVE",
                    "Sinh viên không phải thành viên đang hoạt động (ACTIVE) của lớp học này."
            );
        }

        Instant now = clock.instant();
        if (!dto.dueAt().isAfter(now)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_REVISION_DUE_AT",
                    "Thời hạn nộp lại (dueAt) phải ở trong tương lai."
            );
        }

        if (dto.sourceSubmissionId() != null) {
            Submission source = submissionRepository.findById(dto.sourceSubmissionId())
                    .orElseThrow(() -> new ApiException(
                            HttpStatus.NOT_FOUND,
                            "SUBMISSION_NOT_FOUND",
                            "Không tìm thấy bài nộp gốc (sourceSubmissionId)."
                    ));
            if (!Objects.equals(source.getAssignmentId(), assignmentId)
                    || !Objects.equals(source.getStudentId(), studentId)) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "INVALID_SOURCE_SUBMISSION",
                        "Bài nộp gốc không thuộc về sinh viên hoặc bài tập này."
                );
            }
        }

        RevisionRequest entity = new RevisionRequest(
                assignmentId,
                studentId,
                dto.sourceSubmissionId(),
                dto.dueAt(),
                dto.reason().trim()
        );
        entity.setRequestedAt(now);
        RevisionRequest saved = revisionRequestRepository.save(entity);

        auditService.log(
                currentUser.getUserId(),
                ACTION_REVISION_REQUESTED,
                TARGET_REVISION_REQUEST,
                saved.getRevisionRequestId(),
                request,
                "AssignmentId=" + assignmentId + ", StudentId=" + studentId + ", DueAt=" + saved.getDueAt()
        );

        return RevisionRequestDto.from(saved, false);
    }

    /**
     * Khong giu DB transaction khi stream tep ETag/304 & Range/206 qua mang LAN.
     */
    public void downloadSubmissionFile(
            Long fileId,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        User currentUser = currentUserProvider.getCurrentUser();

        SubmissionFile submissionFile = submissionFileRepository.findById(fileId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "FILE_NOT_FOUND",
                        "Không tìm thấy tệp bài nộp."
                ));

        Submission submission = submissionRepository.findById(submissionFile.getSubmissionId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "SUBMISSION_NOT_FOUND",
                        "Không tìm thấy bản nộp của tệp này."
                ));

        Assignment assignment = loadAssignmentOrThrow(submission.getAssignmentId());
        Classroom classroom = loadClassroomOrThrow(assignment.getClassId());

        // Kiem tra quyen so huu nghiem ngat (TC09 - chong IDOR)
        if (currentUser.getRole() == UserRole.STUDENT) {
            if (!Objects.equals(submission.getStudentId(), currentUser.getUserId())) {
                auditService.logAccessDenied(
                        currentUser.getUserId(),
                        TARGET_SUBMISSION_FILE,
                        fileId,
                        request,
                        "IDOR bị chặn: sinh viên " + currentUser.getUserId()
                                + " cố tải tệp bài nộp của sinh viên " + submission.getStudentId()
                );
                throw new ApiException(
                        HttpStatus.FORBIDDEN,
                        "ACCESS_DENIED",
                        "Bạn không có quyền tải tệp bài nộp của sinh viên khác."
                );
            }
        } else if (currentUser.getRole() == UserRole.TEACHER) {
            if (!Objects.equals(classroom.getTeacherId(), currentUser.getUserId())) {
                auditService.logAccessDenied(
                        currentUser.getUserId(),
                        TARGET_SUBMISSION_FILE,
                        fileId,
                        request,
                        "Giảng viên " + currentUser.getUserId()
                                + " cố tải tệp bài nộp ngoài lớp phụ trách (classId=" + classroom.getClassId() + ")"
                );
                throw new ApiException(
                        HttpStatus.FORBIDDEN,
                        "ACCESS_DENIED",
                        "Bạn không phải giảng viên phụ trách lớp học của tệp bài nộp này."
                );
            }
        } else {
            auditService.logAccessDenied(
                    currentUser.getUserId(),
                    TARGET_SUBMISSION_FILE,
                    fileId,
                    request,
                    "Vai trò " + currentUser.getRole() + " không được phép tải tệp bài nộp"
            );
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "ACCESS_DENIED",
                    "Bạn không có quyền tải tệp bài nộp."
            );
        }

        Path filePath;
        try {
            filePath = storageService.resolveStoragePath(submissionFile.getStorageKey());
        } catch (SecurityException ex) {
            throw new ApiException(HttpStatus.NOT_FOUND, "FILE_NOT_FOUND", "Đường dẫn lưu trữ tệp không hợp lệ.");
        }

        if (!Files.isRegularFile(filePath)) {
            throw new ApiException(
                    HttpStatus.NOT_FOUND,
                    "FILE_CONTENT_MISSING",
                    "Không tìm thấy dữ liệu tệp trên ổ đĩa máy chủ."
            );
        }

        long sizeBytes = submissionFile.getSizeBytes() != null
                ? submissionFile.getSizeBytes()
                : Files.size(filePath);

        HttpDownloadHelper.DownloadOutcome outcome = httpDownloadHelper.streamFile(
                filePath,
                submissionFile.getOriginalName(),
                submissionFile.getSha256(),
                sizeBytes,
                MediaType.APPLICATION_OCTET_STREAM_VALUE,
                request,
                response
        );

        if (!"HEAD".equalsIgnoreCase(request.getMethod())
                && (outcome.statusCode() == HttpServletResponse.SC_OK
                || outcome.statusCode() == HttpServletResponse.SC_PARTIAL_CONTENT)) {
            auditService.log(
                    currentUser.getUserId(),
                    AuditService.ACTION_DOWNLOAD,
                    TARGET_SUBMISSION_FILE,
                    fileId,
                    request,
                    "HTTP " + outcome.statusCode()
                            + ", bytes=" + outcome.bytesWritten()
                            + ", file=" + submissionFile.getOriginalName()
            );
        }
    }

    private List<ClassStudentSubmissionRowDto> buildClassRosterSubmissions(Long assignmentId, Long classId) {
        List<ClassMember> activeMembers =
                classMemberRepository.findByIdClassIdAndStatus(classId, MemberStatus.ACTIVE);
        List<ClassMember> removedMembers =
                classMemberRepository.findByIdClassIdAndStatus(classId, MemberStatus.REMOVED);

        List<Submission> allSubmissions =
                submissionRepository.findByAssignmentIdOrderByStudentIdAscAttemptNoDesc(assignmentId);
        List<SubmissionDto> allSubmissionDtos = mapSubmissionsToDtos(allSubmissions, true);

        Map<Long, List<SubmissionDto>> submissionsByStudent = new LinkedHashMap<>();
        for (SubmissionDto dto : allSubmissionDtos) {
            submissionsByStudent.computeIfAbsent(dto.studentId(), k -> new ArrayList<>()).add(dto);
        }

        Map<Long, MemberStatus> rosterMemberStatus = new LinkedHashMap<>();
        for (ClassMember cm : activeMembers) {
            rosterMemberStatus.put(cm.getId().getStudentId(), MemberStatus.ACTIVE);
        }
        for (ClassMember cm : removedMembers) {
            Long sid = cm.getId().getStudentId();
            if (submissionsByStudent.containsKey(sid)) {
                rosterMemberStatus.putIfAbsent(sid, MemberStatus.REMOVED);
            }
        }
        for (Long submittedStudentId : submissionsByStudent.keySet()) {
            rosterMemberStatus.putIfAbsent(submittedStudentId, MemberStatus.REMOVED);
        }

        Map<Long, User> usersById = rosterMemberStatus.isEmpty()
                ? Map.of()
                : userRepository.findAllById(rosterMemberStatus.keySet()).stream()
                        .collect(Collectors.toMap(User::getUserId, Function.identity(), (a, b) -> a));

        List<Long> sortedStudentIds = new ArrayList<>(rosterMemberStatus.keySet());
        sortedStudentIds.sort((idA, idB) -> {
            User uA = usersById.get(idA);
            User uB = usersById.get(idB);
            String codeA = (uA != null) ? uA.getStudentCode() : null;
            String codeB = (uB != null) ? uB.getStudentCode() : null;
            if (codeA != null && codeB != null) {
                int cmp = codeA.compareToIgnoreCase(codeB);
                if (cmp != 0) {
                    return cmp;
                }
            } else if (codeA != null) {
                return -1;
            } else if (codeB != null) {
                return 1;
            }
            return Long.compare(idA, idB);
        });

        List<ClassStudentSubmissionRowDto> rows = new ArrayList<>(sortedStudentIds.size());
        for (Long sid : sortedStudentIds) {
            User student = usersById.get(sid);
            MemberStatus memberStatus = rosterMemberStatus.get(sid);
            List<SubmissionDto> history = submissionsByStudent.getOrDefault(sid, List.of());
            SubmissionDto latest = history.isEmpty() ? null : history.get(0);

            String submissionStatus;
            if (latest == null) {
                submissionStatus = ClassStudentSubmissionRowDto.STATUS_NOT_SUBMITTED;
            } else if (latest.isLate()) {
                submissionStatus = ClassStudentSubmissionRowDto.STATUS_SUBMITTED_LATE;
            } else {
                submissionStatus = ClassStudentSubmissionRowDto.STATUS_SUBMITTED_ON_TIME;
            }

            rows.add(new ClassStudentSubmissionRowDto(
                    sid,
                    student != null ? student.getStudentCode() : null,
                    student != null ? student.getFullName() : ("Student #" + sid),
                    memberStatus.name(),
                    submissionStatus,
                    latest,
                    history
            ));
        }
        return rows;
    }

    private List<SubmissionDto> mapSubmissionsToDtos(List<Submission> submissions, boolean includeDraftGrade) {
        if (submissions == null || submissions.isEmpty()) {
            return List.of();
        }
        List<Long> submissionIds = submissions.stream()
                .map(Submission::getSubmissionId)
                .filter(Objects::nonNull)
                .toList();

        Map<Long, List<SubmissionFile>> filesBySubmissionId = new HashMap<>();
        if (!submissionIds.isEmpty()) {
            List<SubmissionFile> allFiles = submissionFileRepository.findBySubmissionIdIn(submissionIds);
            for (SubmissionFile sf : allFiles) {
                filesBySubmissionId.computeIfAbsent(sf.getSubmissionId(), k -> new ArrayList<>()).add(sf);
            }
            for (List<SubmissionFile> fileList : filesBySubmissionId.values()) {
                fileList.sort(Comparator
                        .comparing(SubmissionFile::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(SubmissionFile::getSubmissionFileId, Comparator.nullsLast(Comparator.naturalOrder())));
            }
        }

        Map<Long, Grade> gradesBySubmissionId = submissionIds.isEmpty()
                ? Map.of()
                : gradeRepository.findBySubmissionIdIn(submissionIds).stream()
                        .collect(Collectors.toMap(Grade::getSubmissionId, Function.identity(), (a, b) -> a));

        List<SubmissionDto> dtos = new ArrayList<>(submissions.size());
        for (Submission sub : submissions) {
            List<SubmissionFile> subFiles = filesBySubmissionId.getOrDefault(sub.getSubmissionId(), List.of());
            Grade grade = gradesBySubmissionId.get(sub.getSubmissionId());
            dtos.add(SubmissionDto.from(sub, subFiles, grade, includeDraftGrade));
        }
        return dtos;
    }

    private Assignment loadAssignmentOrThrow(Long assignmentId) {
        return assignmentRepository.findById(assignmentId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "ASSIGNMENT_NOT_FOUND",
                        "Không tìm thấy bài tập."
                ));
    }

    private Classroom loadClassroomOrThrow(Long classId) {
        return classroomRepository.findById(classId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "CLASS_NOT_FOUND",
                        "Không tìm thấy lớp học."
                ));
    }

    private int resolveMaxFilesPerSubmission() {
        if (appProperties != null
                && appProperties.storage() != null
                && appProperties.storage().maxFilesPerSubmission() > 0) {
            return appProperties.storage().maxFilesPerSubmission();
        }
        return DEFAULT_MAX_FILES_PER_SUBMISSION;
    }

    private static String parseAndNormalizeClientRequestId(String rawClientRequestId) {
        if (rawClientRequestId == null || rawClientRequestId.isBlank()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_CLIENT_REQUEST_ID",
                    "Thiếu mã định danh yêu cầu nộp bài (clientRequestId)."
            );
        }
        String trimmed = rawClientRequestId.trim();
        if (trimmed.length() != 36) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_CLIENT_REQUEST_ID",
                    "Mã clientRequestId phải là chuỗi UUID chuẩn 36 ký tự."
            );
        }
        try {
            return UUID.fromString(trimmed).toString();
        } catch (IllegalArgumentException ex) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_CLIENT_REQUEST_ID",
                    "Mã clientRequestId không đúng định dạng UUID."
            );
        }
    }
}
