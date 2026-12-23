package com.lan.assignment.assignment.service;

import com.lan.assignment.assignment.dto.AssignmentDetailDto;
import com.lan.assignment.assignment.dto.AssignmentFileDto;
import com.lan.assignment.assignment.dto.AssignmentSummaryDto;
import com.lan.assignment.assignment.dto.CreateAssignmentRequest;
import com.lan.assignment.assignment.dto.LockAssignmentRequest;
import com.lan.assignment.assignment.dto.UpdateAssignmentRequest;
import com.lan.assignment.assignment.entity.Assignment;
import com.lan.assignment.assignment.entity.AssignmentAllowedExtension;
import com.lan.assignment.assignment.entity.AssignmentFile;
import com.lan.assignment.assignment.entity.AssignmentStatus;
import com.lan.assignment.assignment.repository.AssignmentAllowedExtensionRepository;
import com.lan.assignment.assignment.repository.AssignmentFileRepository;
import com.lan.assignment.assignment.repository.AssignmentRepository;
import com.lan.assignment.audit.service.AuditService;
import com.lan.assignment.auth.security.CurrentUserProvider;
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
import com.lan.assignment.submission.repository.SubmissionRepository;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Nghiep vu quan ly Bai tap & Tep de bai (FC-03.01, FC-03.02):
 * - RBAC chat che cho TEACHER (so huu lop), STUDENT (ACTIVE trong lop, chi PUBLISHED), ADMIN (chi xem metadata).
 * - Bat bien FC-03.01: Khi da co bai nop, chi cho phep sua dueAt/lateUntil; cam sua tieu de, mo ta, duoi tep, tep de.
 * - Khong bao gio giu DB connection trong luc stream upload/download tep qua mang LAN.
 */
@Service
public class AssignmentService {

    public static final String ACTION_CREATE_ASSIGNMENT = "CREATE_ASSIGNMENT";
    public static final String ACTION_UPDATE_ASSIGNMENT = "UPDATE_ASSIGNMENT";
    public static final String ACTION_PUBLISH_ASSIGNMENT = "PUBLISH_ASSIGNMENT";
    public static final String ACTION_LOCK_ASSIGNMENT = "LOCK_ASSIGNMENT";
    public static final String ACTION_UNLOCK_ASSIGNMENT = "UNLOCK_ASSIGNMENT";
    public static final String ACTION_ARCHIVE_ASSIGNMENT = "ARCHIVE_ASSIGNMENT";
    public static final String ACTION_UPLOAD_ASSIGNMENT_FILES = "UPLOAD_ASSIGNMENT_FILES";
    public static final String ACTION_DELETE_ASSIGNMENT_FILE = "DELETE_ASSIGNMENT_FILE";

    private static final List<String> FALLBACK_DEFAULT_EXTENSIONS = List.of(
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
            "txt", "md", "csv", "zip", "java", "py", "c", "cpp", "sql", "png", "jpg"
    );

    private final AssignmentRepository assignmentRepository;
    private final AssignmentFileRepository assignmentFileRepository;
    private final AssignmentAllowedExtensionRepository allowedExtensionRepository;
    private final ClassroomRepository classroomRepository;
    private final ClassMemberRepository classMemberRepository;
    private final SubmissionRepository submissionRepository;
    private final StorageService storageService;
    private final HttpDownloadHelper httpDownloadHelper;
    private final CurrentUserProvider currentUserProvider;
    private final AuditService auditService;
    private final TransactionOperations transactionOperations;
    private final Clock clock;
    private final List<String> serverDefaultExtensionsList;
    private final Set<String> serverDefaultExtensionsSet;

    @Autowired
    public AssignmentService(
            AssignmentRepository assignmentRepository,
            AssignmentFileRepository assignmentFileRepository,
            AssignmentAllowedExtensionRepository allowedExtensionRepository,
            ClassroomRepository classroomRepository,
            ClassMemberRepository classMemberRepository,
            SubmissionRepository submissionRepository,
            StorageService storageService,
            HttpDownloadHelper httpDownloadHelper,
            CurrentUserProvider currentUserProvider,
            AuditService auditService,
            AppProperties appProperties,
            PlatformTransactionManager transactionManager
    ) {
        this(
                assignmentRepository,
                assignmentFileRepository,
                allowedExtensionRepository,
                classroomRepository,
                classMemberRepository,
                submissionRepository,
                storageService,
                httpDownloadHelper,
                currentUserProvider,
                auditService,
                appProperties,
                transactionManager != null
                        ? new TransactionTemplate(transactionManager)
                        : TransactionOperations.withoutTransaction(),
                Clock.systemUTC()
        );
    }

    public AssignmentService(
            AssignmentRepository assignmentRepository,
            AssignmentFileRepository assignmentFileRepository,
            AssignmentAllowedExtensionRepository allowedExtensionRepository,
            ClassroomRepository classroomRepository,
            ClassMemberRepository classMemberRepository,
            SubmissionRepository submissionRepository,
            StorageService storageService,
            HttpDownloadHelper httpDownloadHelper,
            CurrentUserProvider currentUserProvider,
            AuditService auditService,
            AppProperties appProperties,
            TransactionOperations transactionOperations,
            Clock clock
    ) {
        this.assignmentRepository = assignmentRepository;
        this.assignmentFileRepository = assignmentFileRepository;
        this.allowedExtensionRepository = allowedExtensionRepository;
        this.classroomRepository = classroomRepository;
        this.classMemberRepository = classMemberRepository;
        this.submissionRepository = submissionRepository;
        this.storageService = storageService;
        this.httpDownloadHelper = httpDownloadHelper;
        this.currentUserProvider = currentUserProvider;
        this.auditService = auditService;
        this.transactionOperations = transactionOperations != null
                ? transactionOperations
                : TransactionOperations.withoutTransaction();
        this.clock = clock != null ? clock : Clock.systemUTC();

        List<String> configured = (appProperties != null
                && appProperties.storage() != null
                && appProperties.storage().defaultAllowedExtensions() != null
                && !appProperties.storage().defaultAllowedExtensions().isEmpty())
                ? appProperties.storage().defaultAllowedExtensions()
                : FALLBACK_DEFAULT_EXTENSIONS;

        Set<String> normalizedSet = new LinkedHashSet<>();
        for (String ext : configured) {
            String cleaned = cleanSingleExtension(ext);
            if (!cleaned.isEmpty()) {
                normalizedSet.add(cleaned);
            }
        }
        if (normalizedSet.isEmpty()) {
            normalizedSet.addAll(FALLBACK_DEFAULT_EXTENSIONS);
        }
        this.serverDefaultExtensionsSet = Collections.unmodifiableSet(normalizedSet);
        this.serverDefaultExtensionsList = List.copyOf(normalizedSet);
    }

    public List<AssignmentSummaryDto> listClassAssignments(Long classId, HttpServletRequest request) {
        User currentUser = currentUserProvider.getCurrentUser();
        Classroom classroom = findClassroomOrThrow(classId);

        List<Assignment> assignments;
        UserRole role = currentUser.getRole();
        if (role == UserRole.ADMIN) {
            assignments = assignmentRepository.findByClassIdOrderByDueAtDesc(classId);
        } else if (role == UserRole.TEACHER) {
            ensureTeacherOwnsClass(currentUser, classroom, "CLASS", classId, request);
            assignments = assignmentRepository.findByClassIdOrderByDueAtDesc(classId);
        } else if (role == UserRole.STUDENT) {
            if (!isActiveStudentInClass(classId, currentUser.getUserId())) {
                denyAccess(
                        currentUser.getUserId(),
                        "CLASS",
                        classId,
                        request,
                        "Sinh viên không thuộc lớp học hoặc đã bị xóa khỏi lớp (classId=" + classId + ")."
                );
            }
            assignments = assignmentRepository.findByClassIdAndStatusOrderByDueAtDesc(
                    classId,
                    AssignmentStatus.PUBLISHED
            );
        } else {
            denyAccess(currentUser.getUserId(), "CLASS", classId, request, "Vai trò không hợp lệ.");
            return List.of();
        }

        List<AssignmentSummaryDto> summaries = new ArrayList<>(assignments.size());
        for (Assignment assignment : assignments) {
            List<String> allowedExts = resolveEffectiveAllowedExtensions(assignment.getAssignmentId());
            int fileCount = assignmentFileRepository
                    .findByAssignmentIdOrderByCreatedAtAsc(assignment.getAssignmentId())
                    .size();
            summaries.add(toSummaryDto(assignment, allowedExts, fileCount));
        }
        return Collections.unmodifiableList(summaries);
    }

    public AssignmentDetailDto createAssignment(
            Long classId,
            CreateAssignmentRequest req,
            HttpServletRequest request
    ) {
        User currentUser = currentUserProvider.getCurrentUser();
        Classroom classroom = findClassroomOrThrow(classId);
        ensureTeacherOwnsClass(currentUser, classroom, "CLASS", classId, request);
        ensureClassActive(classroom);

        String trimmedTitle = trimRequired(req.title(), "Tiêu đề bài tập không được để trống.");
        String trimmedDesc = trimRequired(req.description(), "Mô tả bài tập không được để trống.");
        validateDeadlines(req.dueAt(), req.lateUntil());
        List<String> normalizedCustomExts = normalizeAndValidateCustomExtensions(req.allowedExtensions());

        Assignment saved = transactionOperations.execute(status -> {
            Instant now = clock.instant();
            Assignment entity = new Assignment(
                    classId,
                    trimmedTitle,
                    trimmedDesc,
                    req.dueAt(),
                    req.lateUntil()
            );
            entity.setStatus(AssignmentStatus.DRAFT);
            entity.setIsLocked(Boolean.FALSE);
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);

            Assignment persisted = assignmentRepository.save(entity);
            saveAllowedExtensionRows(persisted.getAssignmentId(), normalizedCustomExts);
            return persisted;
        });

        auditService.log(
                currentUser.getUserId(),
                ACTION_CREATE_ASSIGNMENT,
                "ASSIGNMENT",
                saved.getAssignmentId(),
                request,
                "Tạo bài tập nháp '" + saved.getTitle() + "' trong lớp " + classId
        );

        List<String> effectiveExts = normalizedCustomExts.isEmpty()
                ? serverDefaultExtensionsList
                : normalizedCustomExts;
        return toDetailDto(saved, classroom, effectiveExts, List.of());
    }

    public AssignmentDetailDto getAssignmentDetail(Long assignmentId, HttpServletRequest request) {
        User currentUser = currentUserProvider.getCurrentUser();
        Assignment assignment = findAssignmentOrThrow(assignmentId);
        Classroom classroom = findClassroomOrThrow(assignment.getClassId());

        UserRole role = currentUser.getRole();
        if (role == UserRole.ADMIN) {
            // Read-only allowed on any status
        } else if (role == UserRole.TEACHER) {
            ensureTeacherOwnsClass(currentUser, classroom, "ASSIGNMENT", assignmentId, request);
        } else if (role == UserRole.STUDENT) {
            if (!isActiveStudentInClass(classroom.getClassId(), currentUser.getUserId())) {
                denyAccess(
                        currentUser.getUserId(),
                        "ASSIGNMENT",
                        assignmentId,
                        request,
                        "Sinh viên không phải thành viên ACTIVE của lớp chứa bài tập " + assignmentId
                );
            }
            if (assignment.getStatus() != AssignmentStatus.PUBLISHED) {
                denyAccess(
                        currentUser.getUserId(),
                        "ASSIGNMENT",
                        assignmentId,
                        request,
                        "Sinh viên cố truy cập bài tập chưa ở trạng thái PUBLISHED (assignmentId=" + assignmentId + ")"
                );
            }
        } else {
            denyAccess(currentUser.getUserId(), "ASSIGNMENT", assignmentId, request, "Vai trò không hợp lệ.");
        }

        return buildDetailDto(assignment, classroom);
    }

    public AssignmentDetailDto updateAssignment(
            Long assignmentId,
            UpdateAssignmentRequest req,
            HttpServletRequest request
    ) {
        User currentUser = currentUserProvider.getCurrentUser();
        Assignment assignment = findAssignmentOrThrow(assignmentId);
        Classroom classroom = findClassroomOrThrow(assignment.getClassId());
        ensureTeacherOwnsClass(currentUser, classroom, "ASSIGNMENT", assignmentId, request);
        ensureClassActive(classroom);
        ensureAssignmentNotArchived(assignment);

        String newTitle = trimRequired(req.title(), "Tiêu đề bài tập không được để trống.");
        String newDescription = trimRequired(req.description(), "Mô tả bài tập không được để trống.");
        validateDeadlines(req.dueAt(), req.lateUntil());
        List<String> requestedCustomExts = normalizeAndValidateCustomExtensions(req.allowedExtensions());
        Set<String> requestedEffectiveSet = requestedCustomExts.isEmpty()
                ? serverDefaultExtensionsSet
                : Set.copyOf(requestedCustomExts);

        Assignment updated = transactionOperations.execute(status -> {
            Assignment current = findAssignmentOrThrow(assignmentId);
            ensureAssignmentNotArchived(current);

            List<String> currentEffectiveList = resolveEffectiveAllowedExtensions(assignmentId);
            Set<String> currentEffectiveSet = Set.copyOf(currentEffectiveList);
            boolean hasSubmissions = submissionRepository.existsByAssignmentId(assignmentId);

            if (hasSubmissions) {
                String currentTitle = current.getTitle() != null ? current.getTitle().trim() : "";
                String currentDesc = current.getDescription() != null ? current.getDescription().trim() : "";
                boolean metadataChanged = !Objects.equals(currentTitle, newTitle)
                        || !Objects.equals(currentDesc, newDescription)
                        || !Objects.equals(currentEffectiveSet, requestedEffectiveSet);
                if (metadataChanged) {
                    throw new ApiException(
                            HttpStatus.CONFLICT,
                            "ASSIGNMENT_HAS_SUBMISSIONS",
                            "Bài tập đã có sinh viên nộp bài; chỉ được phép điều chỉnh hạn nộp (dueAt, lateUntil)."
                    );
                }
                current.setDueAt(req.dueAt());
                current.setLateUntil(req.lateUntil());
                current.setUpdatedAt(clock.instant());
                return assignmentRepository.save(current);
            }

            current.setTitle(newTitle);
            current.setDescription(newDescription);
            current.setDueAt(req.dueAt());
            current.setLateUntil(req.lateUntil());
            current.setUpdatedAt(clock.instant());
            Assignment savedEntity = assignmentRepository.save(current);

            allowedExtensionRepository.deleteByIdAssignmentId(assignmentId);
            allowedExtensionRepository.flush();
            saveAllowedExtensionRows(assignmentId, requestedCustomExts);
            return savedEntity;
        });

        auditService.log(
                currentUser.getUserId(),
                ACTION_UPDATE_ASSIGNMENT,
                "ASSIGNMENT",
                assignmentId,
                request,
                "Cập nhật bài tập '" + updated.getTitle() + "'"
        );

        return buildDetailDto(updated, classroom);
    }

    public AssignmentDetailDto publishAssignment(Long assignmentId, HttpServletRequest request) {
        User currentUser = currentUserProvider.getCurrentUser();
        Assignment assignment = findAssignmentOrThrow(assignmentId);
        Classroom classroom = findClassroomOrThrow(assignment.getClassId());
        ensureTeacherOwnsClass(currentUser, classroom, "ASSIGNMENT", assignmentId, request);
        ensureClassActive(classroom);
        ensureAssignmentNotArchived(assignment);

        if (assignment.getStatus() == AssignmentStatus.PUBLISHED) {
            return buildDetailDto(assignment, classroom);
        }

        Instant now = clock.instant();
        if (assignment.getDueAt() == null || !assignment.getDueAt().isAfter(now)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "DEADLINE_IN_PAST",
                    "Hạn nộp (dueAt) phải nằm trong tương lai khi công bố bài tập."
            );
        }
        validateDeadlines(assignment.getDueAt(), assignment.getLateUntil());

        Assignment published = transactionOperations.execute(status -> {
            Assignment current = findAssignmentOrThrow(assignmentId);
            ensureAssignmentNotArchived(current);
            if (current.getStatus() == AssignmentStatus.PUBLISHED) {
                return current;
            }
            Instant publishTime = clock.instant();
            if (current.getDueAt() == null || !current.getDueAt().isAfter(publishTime)) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "DEADLINE_IN_PAST",
                        "Hạn nộp (dueAt) phải nằm trong tương lai khi công bố bài tập."
                );
            }
            validateDeadlines(current.getDueAt(), current.getLateUntil());
            current.setStatus(AssignmentStatus.PUBLISHED);
            current.setPublishedAt(publishTime);
            current.setUpdatedAt(publishTime);
            return assignmentRepository.save(current);
        });

        auditService.log(
                currentUser.getUserId(),
                ACTION_PUBLISH_ASSIGNMENT,
                "ASSIGNMENT",
                assignmentId,
                request,
                "Công bố bài tập '" + published.getTitle() + "'"
        );

        return buildDetailDto(published, classroom);
    }

    public AssignmentDetailDto lockAssignment(
            Long assignmentId,
            LockAssignmentRequest req,
            HttpServletRequest request
    ) {
        User currentUser = currentUserProvider.getCurrentUser();
        Assignment assignment = findAssignmentOrThrow(assignmentId);
        Classroom classroom = findClassroomOrThrow(assignment.getClassId());
        ensureTeacherOwnsClass(currentUser, classroom, "ASSIGNMENT", assignmentId, request);
        ensureClassActive(classroom);
        ensureAssignmentNotArchived(assignment);

        boolean targetLocked = Boolean.TRUE.equals(req.locked());
        Assignment updated = transactionOperations.execute(status -> {
            Assignment current = findAssignmentOrThrow(assignmentId);
            ensureAssignmentNotArchived(current);
            current.setIsLocked(targetLocked);
            current.setUpdatedAt(clock.instant());
            return assignmentRepository.save(current);
        });

        auditService.log(
                currentUser.getUserId(),
                targetLocked ? ACTION_LOCK_ASSIGNMENT : ACTION_UNLOCK_ASSIGNMENT,
                "ASSIGNMENT",
                assignmentId,
                request,
                (targetLocked ? "Khóa nộp bài tập '" : "Mở khóa nộp bài tập '") + updated.getTitle() + "'"
        );

        return buildDetailDto(updated, classroom);
    }

    public AssignmentDetailDto archiveAssignment(Long assignmentId, HttpServletRequest request) {
        User currentUser = currentUserProvider.getCurrentUser();
        Assignment assignment = findAssignmentOrThrow(assignmentId);
        Classroom classroom = findClassroomOrThrow(assignment.getClassId());
        ensureTeacherOwnsClass(currentUser, classroom, "ASSIGNMENT", assignmentId, request);

        if (assignment.getStatus() == AssignmentStatus.ARCHIVED) {
            return buildDetailDto(assignment, classroom);
        }

        Assignment archived = transactionOperations.execute(status -> {
            Assignment current = findAssignmentOrThrow(assignmentId);
            if (current.getStatus() != AssignmentStatus.ARCHIVED) {
                current.setStatus(AssignmentStatus.ARCHIVED);
                current.setUpdatedAt(clock.instant());
                return assignmentRepository.save(current);
            }
            return current;
        });

        auditService.log(
                currentUser.getUserId(),
                ACTION_ARCHIVE_ASSIGNMENT,
                "ASSIGNMENT",
                assignmentId,
                request,
                "Lưu trữ bài tập '" + archived.getTitle() + "'"
        );

        return buildDetailDto(archived, classroom);
    }

    /**
     * Tai tep dinh kem de bai len may chu:
     * 1. Kiem tra nhanh quyen & rang buoc nghiep vu (khong giu transaction trong luc stream).
     * 2. Stream single-pass 64 KiB + SHA-256 + Tika vao data/tmp.
     * 3. ATOMIC_MOVE sang data/storage va luu AssignmentFiles trong giao dich ngan;
     *    neu DB nem loi thi xoa toan bo tep da di chuyen de khong sinh tep mo coi.
     */
    public List<AssignmentFileDto> uploadAssignmentFiles(
            Long assignmentId,
            List<MultipartFile> files,
            HttpServletRequest request
    ) {
        User currentUser = currentUserProvider.getCurrentUser();
        Assignment assignment = findAssignmentOrThrow(assignmentId);
        Classroom classroom = findClassroomOrThrow(assignment.getClassId());
        ensureTeacherOwnsClass(currentUser, classroom, "ASSIGNMENT", assignmentId, request);
        ensureClassActive(classroom);
        ensureAssignmentNotArchived(assignment);

        if (submissionRepository.existsByAssignmentId(assignmentId)) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "ASSIGNMENT_HAS_SUBMISSIONS",
                    "Bài tập đã có sinh viên nộp bài; không thể tải thêm tệp đề bài."
            );
        }

        // Stream & Tika-validate voi danh sach duoi tep mac dinh cua he thong (khong giu DB connection)
        List<StagedFile> stagedFiles = storageService.stageAndValidateMultipartFiles(files, null);

        List<Path> movedPaths = new ArrayList<>(stagedFiles.size());
        List<AssignmentFile> entitiesToSave = new ArrayList<>(stagedFiles.size());
        boolean committed = false;

        try {
            Instant createdAt = clock.instant();
            for (StagedFile sf : stagedFiles) {
                String storageKey = storageService.generateStorageKey();
                Path finalPath = storageService.moveAtomicallyFromTmp(sf.tempPath(), storageKey);
                movedPaths.add(finalPath);

                AssignmentFile entity = new AssignmentFile(
                        assignmentId,
                        sf.originalName(),
                        storageKey,
                        sf.sizeBytes(),
                        sf.sha256()
                );
                entity.setCreatedAt(createdAt);
                entitiesToSave.add(entity);
            }

            List<AssignmentFile> savedEntities = transactionOperations.execute(status -> {
                Assignment freshAssignment = findAssignmentOrThrow(assignmentId);
                Classroom freshClassroom = findClassroomOrThrow(freshAssignment.getClassId());
                ensureClassActive(freshClassroom);
                ensureAssignmentNotArchived(freshAssignment);
                if (submissionRepository.existsByAssignmentId(assignmentId)) {
                    throw new ApiException(
                            HttpStatus.CONFLICT,
                            "ASSIGNMENT_HAS_SUBMISSIONS",
                            "Bài tập đã có sinh viên nộp bài; không thể tải thêm tệp đề bài."
                    );
                }

                List<AssignmentFile> persisted = assignmentFileRepository.saveAll(entitiesToSave);
                freshAssignment.setUpdatedAt(clock.instant());
                assignmentRepository.save(freshAssignment);
                return persisted;
            });

            committed = true;

            auditService.log(
                    currentUser.getUserId(),
                    ACTION_UPLOAD_ASSIGNMENT_FILES,
                    "ASSIGNMENT",
                    assignmentId,
                    request,
                    "Tải lên " + savedEntities.size() + " tệp đề bài cho bài tập " + assignmentId
            );

            return savedEntities.stream()
                    .map(AssignmentService::toFileDto)
                    .toList();
        } catch (IOException ioEx) {
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "STORAGE_IO_ERROR",
                    "Không thể di chuyển tệp đề bài vào kho lưu trữ chính."
            );
        } finally {
            if (!committed) {
                storageService.deleteAllQuietly(stagedFiles);
                for (Path movedPath : movedPaths) {
                    storageService.deleteQuietly(movedPath);
                }
            }
        }
    }

    public void deleteAssignmentFile(Long assignmentId, Long fileId, HttpServletRequest request) {
        User currentUser = currentUserProvider.getCurrentUser();
        Assignment assignment = findAssignmentOrThrow(assignmentId);
        Classroom classroom = findClassroomOrThrow(assignment.getClassId());
        ensureTeacherOwnsClass(currentUser, classroom, "ASSIGNMENT", assignmentId, request);
        ensureClassActive(classroom);
        ensureAssignmentNotArchived(assignment);

        if (submissionRepository.existsByAssignmentId(assignmentId)) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "ASSIGNMENT_HAS_SUBMISSIONS",
                    "Bài tập đã có sinh viên nộp bài; không thể xóa tệp đề bài."
            );
        }

        AssignmentFile file = assignmentFileRepository.findById(fileId)
                .filter(f -> Objects.equals(f.getAssignmentId(), assignmentId))
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "FILE_NOT_FOUND",
                        "Không tìm thấy tệp đề bài."
                ));

        String storageKey = file.getStorageKey();
        String originalName = file.getOriginalName();

        transactionOperations.executeWithoutResult(status -> {
            Assignment freshAssignment = findAssignmentOrThrow(assignmentId);
            ensureAssignmentNotArchived(freshAssignment);
            if (submissionRepository.existsByAssignmentId(assignmentId)) {
                throw new ApiException(
                        HttpStatus.CONFLICT,
                        "ASSIGNMENT_HAS_SUBMISSIONS",
                        "Bài tập đã có sinh viên nộp bài; không thể xóa tệp đề bài."
                );
            }
            assignmentFileRepository.delete(file);
            freshAssignment.setUpdatedAt(clock.instant());
            assignmentRepository.save(freshAssignment);
        });

        try {
            Path physicalPath = storageService.resolveStoragePath(storageKey);
            storageService.deleteQuietly(physicalPath);
        } catch (SecurityException ignored) {
            // Khong xoa ngoai pham vi storageDir
        }

        auditService.log(
                currentUser.getUserId(),
                ACTION_DELETE_ASSIGNMENT_FILE,
                "ASSIGNMENT_FILE",
                fileId,
                request,
                "Xóa tệp đề bài '" + originalName + "' khỏi bài tập " + assignmentId
        );
    }

    /**
     * Stream tep de bai qua HTTP/1.1 ho tro ETag/If-None-Match (304), Range (206/416),
     * Content-Disposition RFC 5987 tieng Viet, va ghi AuditLog DOWNLOAD khi 200 hoac 206.
     */
    public void downloadAssignmentFile(
            Long fileId,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        User currentUser = currentUserProvider.getCurrentUser();
        AssignmentFile file = assignmentFileRepository.findById(fileId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "FILE_NOT_FOUND",
                        "Không tìm thấy tệp đề bài."
                ));
        Assignment assignment = findAssignmentOrThrow(file.getAssignmentId());
        Classroom classroom = findClassroomOrThrow(assignment.getClassId());

        boolean authorized = false;
        if (currentUser.getRole() == UserRole.ADMIN) {
            authorized = true;
        } else if (currentUser.getRole() == UserRole.TEACHER
                && Objects.equals(classroom.getTeacherId(), currentUser.getUserId())) {
            authorized = true;
        } else if (currentUser.getRole() == UserRole.STUDENT
                && assignment.getStatus() == AssignmentStatus.PUBLISHED
                && isActiveStudentInClass(classroom.getClassId(), currentUser.getUserId())) {
            authorized = true;
        }

        if (!authorized) {
            denyAccess(
                    currentUser.getUserId(),
                    "ASSIGNMENT_FILE",
                    fileId,
                    request,
                    "Truy cập tải tệp đề bài trái phép (fileId=" + fileId + ", assignmentId="
                            + assignment.getAssignmentId() + ")"
            );
        }

        Path filePath;
        try {
            filePath = storageService.resolveStoragePath(file.getStorageKey());
        } catch (SecurityException ex) {
            throw new ApiException(HttpStatus.NOT_FOUND, "FILE_NOT_FOUND", "Đường dẫn tệp đề bài không hợp lệ.");
        }
        if (!Files.isRegularFile(filePath)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "FILE_NOT_FOUND", "Tệp vật lý không tồn tại trên máy chủ.");
        }

        boolean inlineRequested = request != null
                && ("true".equalsIgnoreCase(request.getParameter("inline"))
                || "1".equalsIgnoreCase(request.getParameter("inline")));
        InlineMediaResolution media = resolveAssignmentFileMedia(file.getOriginalName(), inlineRequested);
        boolean effectiveInline = inlineRequested && media.inlineAllowed();

        HttpDownloadHelper.DownloadOutcome outcome;
        try {
            outcome = httpDownloadHelper.streamFile(
                    filePath,
                    file.getOriginalName(),
                    file.getSha256(),
                    file.getSizeBytes() != null ? file.getSizeBytes() : -1L,
                    media.contentType(),
                    effectiveInline,
                    request,
                    response
            );
        } catch (IOException ex) {
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "STORAGE_IO_ERROR",
                    "Lỗi truyền tải tệp đề bài xuống máy khách."
            );
        }

        if (!effectiveInline
                && !"HEAD".equalsIgnoreCase(request.getMethod())
                && (outcome.statusCode() == HttpServletResponse.SC_OK
                || outcome.statusCode() == HttpServletResponse.SC_PARTIAL_CONTENT)) {
            auditService.log(
                    currentUser.getUserId(),
                    AuditService.ACTION_DOWNLOAD,
                    "ASSIGNMENT_FILE",
                    fileId,
                    request,
                    "Tải tệp đề bài '" + file.getOriginalName() + "' (HTTP "
                            + outcome.statusCode() + ", " + outcome.bytesWritten() + " bytes)"
            );
        }
    }

    private record InlineMediaResolution(String contentType, boolean inlineAllowed) {
    }

    private static InlineMediaResolution resolveAssignmentFileMedia(String originalName, boolean inlineRequested) {
        String ext = "";
        if (originalName != null) {
            int dot = originalName.lastIndexOf('.');
            if (dot >= 0 && dot + 1 < originalName.length()) {
                ext = originalName.substring(dot + 1).trim().toLowerCase(Locale.ROOT);
            }
        }
        return switch (ext) {
            case "pdf" -> new InlineMediaResolution(MediaType.APPLICATION_PDF_VALUE, true);
            case "png" -> new InlineMediaResolution(MediaType.IMAGE_PNG_VALUE, true);
            case "jpg", "jpeg" -> new InlineMediaResolution(MediaType.IMAGE_JPEG_VALUE, true);
            case "gif" -> new InlineMediaResolution(MediaType.IMAGE_GIF_VALUE, true);
            case "webp" -> new InlineMediaResolution("image/webp", true);
            case "txt", "md", "csv", "log", "java", "py", "c", "cpp", "h", "hpp",
                 "cs", "js", "ts", "tsx", "jsx", "sql", "json", "xml", "yml",
                 "yaml", "sh", "ps1", "properties" -> inlineRequested
                    ? new InlineMediaResolution("text/plain; charset=UTF-8", true)
                    : new InlineMediaResolution(
                            MediaTypeFactory.getMediaType(originalName)
                                    .map(MediaType::toString)
                                    .orElse(MediaType.TEXT_PLAIN_VALUE),
                            false
                    );
            default -> new InlineMediaResolution(
                    MediaTypeFactory.getMediaType(originalName != null ? originalName : "")
                            .map(MediaType::toString)
                            .orElse(MediaType.APPLICATION_OCTET_STREAM_VALUE),
                    false
            );
        };
    }

    public List<String> resolveEffectiveAllowedExtensions(Long assignmentId) {
        List<AssignmentAllowedExtension> rows = allowedExtensionRepository.findByIdAssignmentId(assignmentId);
        if (rows == null || rows.isEmpty()) {
            return serverDefaultExtensionsList;
        }
        Set<String> custom = new LinkedHashSet<>();
        for (AssignmentAllowedExtension row : rows) {
            if (row != null && row.getId() != null && row.getId().getExtension() != null) {
                String cleaned = cleanSingleExtension(row.getId().getExtension());
                if (!cleaned.isEmpty()) {
                    custom.add(cleaned);
                }
            }
        }
        return custom.isEmpty() ? serverDefaultExtensionsList : List.copyOf(custom);
    }

    private AssignmentDetailDto buildDetailDto(Assignment assignment, Classroom classroom) {
        List<String> effectiveExts = resolveEffectiveAllowedExtensions(assignment.getAssignmentId());
        List<AssignmentFileDto> fileDtos = assignmentFileRepository
                .findByAssignmentIdOrderByCreatedAtAsc(assignment.getAssignmentId())
                .stream()
                .map(AssignmentService::toFileDto)
                .toList();
        return toDetailDto(assignment, classroom, effectiveExts, fileDtos);
    }

    private void saveAllowedExtensionRows(Long assignmentId, List<String> normalizedExtensions) {
        if (normalizedExtensions == null || normalizedExtensions.isEmpty()) {
            return;
        }
        List<AssignmentAllowedExtension> entities = new ArrayList<>(normalizedExtensions.size());
        for (String ext : normalizedExtensions) {
            entities.add(new AssignmentAllowedExtension(assignmentId, ext));
        }
        allowedExtensionRepository.saveAll(entities);
    }

    private List<String> normalizeAndValidateCustomExtensions(List<String> rawExtensions) {
        if (rawExtensions == null || rawExtensions.isEmpty()) {
            return List.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String raw : rawExtensions) {
            String cleaned = cleanSingleExtension(raw);
            if (cleaned.isEmpty() || !serverDefaultExtensionsSet.contains(cleaned)) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "INVALID_EXTENSION",
                        "Định dạng tệp không hợp lệ hoặc không được hệ thống hỗ trợ: "
                                + (raw == null ? "null" : raw)
                );
            }
            normalized.add(cleaned);
        }
        return List.copyOf(normalized);
    }

    private static String cleanSingleExtension(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        while (trimmed.startsWith(".")) {
            trimmed = trimmed.substring(1).trim();
        }
        return trimmed;
    }

    private static void validateDeadlines(Instant dueAt, Instant lateUntil) {
        if (dueAt == null) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_DEADLINE",
                    "Hạn nộp chính thức (dueAt) không được để trống."
            );
        }
        if (lateUntil != null && !lateUntil.isAfter(dueAt)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_DEADLINE",
                    "Hạn chót nộp trễ (lateUntil) phải sau hạn nộp chính thức (dueAt)."
            );
        }
    }

    private static String trimRequired(String value, String errorMessage) {
        if (value == null || value.trim().isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", errorMessage);
        }
        return value.trim();
    }

    private Classroom findClassroomOrThrow(Long classId) {
        return classroomRepository.findById(classId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "CLASS_NOT_FOUND",
                        "Không tìm thấy lớp học."
                ));
    }

    private Assignment findAssignmentOrThrow(Long assignmentId) {
        return assignmentRepository.findById(assignmentId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "ASSIGNMENT_NOT_FOUND",
                        "Không tìm thấy bài tập."
                ));
    }

    private boolean isActiveStudentInClass(Long classId, Long studentId) {
        return classMemberRepository.findByIdClassIdAndIdStudentId(classId, studentId)
                .map(cm -> cm.getStatus() == MemberStatus.ACTIVE)
                .orElse(false);
    }

    private void ensureTeacherOwnsClass(
            User currentUser,
            Classroom classroom,
            String targetType,
            Long targetId,
            HttpServletRequest request
    ) {
        if (currentUser.getRole() != UserRole.TEACHER
                || !Objects.equals(classroom.getTeacherId(), currentUser.getUserId())) {
            denyAccess(
                    currentUser.getUserId(),
                    targetType,
                    targetId,
                    request,
                    "Người dùng không phải giáo viên sở hữu lớp " + classroom.getClassId()
            );
        }
    }

    private static void ensureClassActive(Classroom classroom) {
        if (classroom.getStatus() != ClassStatus.ACTIVE) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "CLASS_ARCHIVED",
                    "Lớp học đã lưu trữ; không thể thay đổi bài tập."
            );
        }
    }

    private static void ensureAssignmentNotArchived(Assignment assignment) {
        if (assignment.getStatus() == AssignmentStatus.ARCHIVED) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "ASSIGNMENT_ARCHIVED",
                    "Bài tập đã lưu trữ; không thể chỉnh sửa."
            );
        }
    }

    private void denyAccess(
            Long actorId,
            String targetType,
            Long targetId,
            HttpServletRequest request,
            String reason
    ) {
        auditService.logAccessDenied(actorId, targetType, targetId, request, reason);
        throw new ApiException(
                HttpStatus.FORBIDDEN,
                "FORBIDDEN",
                "Bạn không có quyền thực hiện thao tác này."
        );
    }

    private static AssignmentSummaryDto toSummaryDto(
            Assignment assignment,
            List<String> allowedExtensions,
            int fileCount
    ) {
        return new AssignmentSummaryDto(
                assignment.getAssignmentId(),
                assignment.getClassId(),
                assignment.getTitle(),
                assignment.getStatus().name(),
                Boolean.TRUE.equals(assignment.getIsLocked()),
                assignment.getDueAt(),
                assignment.getLateUntil(),
                assignment.getPublishedAt(),
                allowedExtensions,
                fileCount
        );
    }

    private static AssignmentDetailDto toDetailDto(
            Assignment assignment,
            Classroom classroom,
            List<String> allowedExtensions,
            List<AssignmentFileDto> files
    ) {
        return new AssignmentDetailDto(
                assignment.getAssignmentId(),
                assignment.getClassId(),
                classroom.getClassName(),
                assignment.getTitle(),
                assignment.getDescription(),
                assignment.getStatus().name(),
                Boolean.TRUE.equals(assignment.getIsLocked()),
                assignment.getDueAt(),
                assignment.getLateUntil(),
                allowedExtensions,
                files
        );
    }

    private static AssignmentFileDto toFileDto(AssignmentFile file) {
        return new AssignmentFileDto(
                file.getAssignmentFileId(),
                file.getOriginalName(),
                file.getSizeBytes() != null ? file.getSizeBytes() : 0L,
                file.getSha256(),
                "/api/v1/assignment-files/" + file.getAssignmentFileId() + "/download"
        );
    }
}
