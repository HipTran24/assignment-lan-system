package com.lan.assignment.submission.service;

import com.lan.assignment.assignment.entity.Assignment;
import com.lan.assignment.assignment.entity.AssignmentStatus;
import com.lan.assignment.assignment.repository.AssignmentRepository;
import com.lan.assignment.classroom.entity.ClassMember;
import com.lan.assignment.classroom.entity.ClassStatus;
import com.lan.assignment.classroom.entity.Classroom;
import com.lan.assignment.classroom.entity.MemberStatus;
import com.lan.assignment.classroom.repository.ClassMemberRepository;
import com.lan.assignment.classroom.repository.ClassroomRepository;
import com.lan.assignment.common.error.ApiException;
import com.lan.assignment.common.storage.StagedFile;
import com.lan.assignment.common.storage.StorageService;
import com.lan.assignment.grading.entity.Grade;
import com.lan.assignment.grading.repository.GradeRepository;
import com.lan.assignment.submission.dto.SubmissionDto;
import com.lan.assignment.submission.entity.RevisionRequest;
import com.lan.assignment.submission.entity.Submission;
import com.lan.assignment.submission.entity.SubmissionFile;
import com.lan.assignment.submission.repository.RevisionRequestRepository;
import com.lan.assignment.submission.repository.SubmissionFileRepository;
import com.lan.assignment.submission.repository.SubmissionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Bean giao dich ngan (Buoc 4 & Buoc 5 cua quy trinh nop bai 6 buoc):
 * - Khoa dong ClassMembers(ClassId, StudentId) bang SELECT ... FOR UPDATE
 * - Re-check ClientRequestId, trang thai lop/bai/han nop/RevisionRequest
 * - Tinh AttemptNo tiep theo, luu Submissions + SubmissionFiles
 * - Di chuyen nguyen tu (ATOMIC_MOVE) tep tu data/tmp sang data/storage truoc khi commit;
 *   tu dong don sach tep neu DB loi hoac rollback (0 tep mo coi).
 */
@Service
public class SubmissionTxService {

    public record DeadlineResolution(
            Instant dueAtSnapshot,
            Long revisionRequestId
    ) {
    }

    public record TxCommitResult(
            SubmissionDto submission,
            boolean idempotentReplay,
            long totalBytes
    ) {
    }

    private final AssignmentRepository assignmentRepository;
    private final ClassroomRepository classroomRepository;
    private final ClassMemberRepository classMemberRepository;
    private final SubmissionRepository submissionRepository;
    private final SubmissionFileRepository submissionFileRepository;
    private final RevisionRequestRepository revisionRequestRepository;
    private final GradeRepository gradeRepository;
    private final StorageService storageService;
    private final Clock clock;

    @Autowired
    public SubmissionTxService(
            AssignmentRepository assignmentRepository,
            ClassroomRepository classroomRepository,
            ClassMemberRepository classMemberRepository,
            SubmissionRepository submissionRepository,
            SubmissionFileRepository submissionFileRepository,
            RevisionRequestRepository revisionRequestRepository,
            GradeRepository gradeRepository,
            StorageService storageService
    ) {
        this(
                assignmentRepository,
                classroomRepository,
                classMemberRepository,
                submissionRepository,
                submissionFileRepository,
                revisionRequestRepository,
                gradeRepository,
                storageService,
                Clock.systemUTC()
        );
    }

    public SubmissionTxService(
            AssignmentRepository assignmentRepository,
            ClassroomRepository classroomRepository,
            ClassMemberRepository classMemberRepository,
            SubmissionRepository submissionRepository,
            SubmissionFileRepository submissionFileRepository,
            RevisionRequestRepository revisionRequestRepository,
            GradeRepository gradeRepository,
            StorageService storageService,
            Clock clock
    ) {
        this.assignmentRepository = assignmentRepository;
        this.classroomRepository = classroomRepository;
        this.classMemberRepository = classMemberRepository;
        this.submissionRepository = submissionRepository;
        this.submissionFileRepository = submissionFileRepository;
        this.revisionRequestRepository = revisionRequestRepository;
        this.gradeRepository = gradeRepository;
        this.storageService = storageService;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TxCommitResult commitStagedSubmission(
            Long assignmentId,
            Long studentId,
            String normalizedClientRequestId,
            List<StagedFile> stagedFiles
    ) {
        List<Path> movedTargetPaths = new ArrayList<>(stagedFiles.size());
        try {
            // 1. Re-check nhanh ClientRequestId truoc khi khoa dong
            Optional<Submission> preLockExisting =
                    submissionRepository.findByStudentIdAndClientRequestId(studentId, normalizedClientRequestId);
            if (preLockExisting.isPresent()) {
                storageService.deleteAllQuietly(stagedFiles);
                return resolveExistingSubmissionOrThrow(preLockExisting.get(), assignmentId);
            }

            Assignment assignment = assignmentRepository.findById(assignmentId)
                    .orElseThrow(() -> new ApiException(
                            HttpStatus.NOT_FOUND,
                            "ASSIGNMENT_NOT_FOUND",
                            "Không tìm thấy bài tập."
                    ));

            Classroom classroom = classroomRepository.findById(assignment.getClassId())
                    .orElseThrow(() -> new ApiException(
                            HttpStatus.NOT_FOUND,
                            "CLASS_NOT_FOUND",
                            "Không tìm thấy lớp học của bài tập."
                    ));

            // 2. Khoa dong ClassMembers(ClassId, StudentId) bang SELECT ... FOR UPDATE (TC12)
            ClassMember lockedMember = classMemberRepository
                    .findForUpdate(classroom.getClassId(), studentId)
                    .orElseThrow(() -> new ApiException(
                            HttpStatus.FORBIDDEN,
                            "CLASS_MEMBERSHIP_INACTIVE",
                            "Bạn không phải thành viên đang hoạt động của lớp học này."
                    ));

            // 3. Re-check ClientRequestId sau khi giu khoa dong (chong race 2 request cung UUID)
            Optional<Submission> postLockExisting =
                    submissionRepository.findByStudentIdAndClientRequestId(studentId, normalizedClientRequestId);
            if (postLockExisting.isPresent()) {
                storageService.deleteAllQuietly(stagedFiles);
                return resolveExistingSubmissionOrThrow(postLockExisting.get(), assignmentId);
            }

            if (lockedMember.getStatus() != MemberStatus.ACTIVE) {
                throw new ApiException(
                        HttpStatus.FORBIDDEN,
                        "CLASS_MEMBERSHIP_INACTIVE",
                        "Bạn đã bị loại khỏi lớp học, không thể nộp bài mới."
                );
            }

            if (classroom.getStatus() != ClassStatus.ACTIVE) {
                throw new ApiException(
                        HttpStatus.CONFLICT,
                        "CLASS_ARCHIVED",
                        "Lớp học đã được lưu trữ, không thể nộp bài mới."
                );
            }

            if (assignment.getStatus() != AssignmentStatus.PUBLISHED) {
                throw new ApiException(
                        HttpStatus.CONFLICT,
                        "ASSIGNMENT_NOT_PUBLISHED",
                        "Bài tập chưa mở hoặc đã được lưu trữ, không thể nộp bài."
                );
            }

            if (Boolean.TRUE.equals(assignment.getIsLocked())) {
                throw new ApiException(
                        HttpStatus.LOCKED,
                        "ASSIGNMENT_LOCKED",
                        "Bài tập đang bị giảng viên khóa nhận bài."
                );
            }

            Instant submittedAt = clock.instant();
            DeadlineResolution deadline = resolveDeadlineOrThrow(assignment, studentId, submittedAt);

            int nextAttemptNo = submissionRepository.findMaxAttemptNo(assignmentId, studentId) + 1;

            Submission submission = new Submission(
                    assignmentId,
                    studentId,
                    nextAttemptNo,
                    normalizedClientRequestId,
                    deadline.dueAtSnapshot(),
                    deadline.revisionRequestId()
            );
            submission.setSubmittedAt(submittedAt);
            Submission savedSubmission = submissionRepository.save(submission);

            registerRollbackFileCleanup(stagedFiles, movedTargetPaths);

            // Buoc 5: ATOMIC_MOVE tu data/tmp sang data/storage truoc khi commit giao dich
            List<SubmissionFile> savedFiles = new ArrayList<>(stagedFiles.size());
            long totalBytes = 0L;
            for (StagedFile staged : stagedFiles) {
                String storageKey = storageService.generateStorageKey();
                Path targetPath = storageService.moveAtomicallyFromTmp(staged.tempPath(), storageKey);
                movedTargetPaths.add(targetPath);
                totalBytes += staged.sizeBytes();

                SubmissionFile fileEntity = new SubmissionFile(
                        savedSubmission.getSubmissionId(),
                        staged.originalName(),
                        storageKey,
                        staged.sizeBytes(),
                        staged.sha256()
                );
                fileEntity.setCreatedAt(submittedAt);
                savedFiles.add(submissionFileRepository.save(fileEntity));
            }

            SubmissionDto dto = SubmissionDto.from(savedSubmission, savedFiles, null, false);
            return new TxCommitResult(dto, false, totalBytes);
        } catch (IOException ioEx) {
            cleanupFilesOnFailure(stagedFiles, movedTargetPaths);
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "STORAGE_IO_ERROR",
                    "Không thể di chuyển tệp bài nộp vào kho lưu trữ chính."
            );
        } catch (RuntimeException ex) {
            cleanupFilesOnFailure(stagedFiles, movedTargetPaths);
            throw ex;
        }
    }

    public DeadlineResolution resolveDeadlineOrThrow(Assignment assignment, Long studentId, Instant now) {
        Long assignmentId = assignment.getAssignmentId();
        Optional<RevisionRequest> unfulfilled = findLatestUnfulfilledRevisionRequest(assignmentId, studentId);
        if (unfulfilled.isPresent()) {
            RevisionRequest rr = unfulfilled.get();
            if (now.isAfter(rr.getDueAt())) {
                throw new ApiException(
                        HttpStatus.CONFLICT,
                        "DEADLINE_EXCEEDED",
                        "Đã quá thời hạn nộp lại riêng (" + rr.getDueAt() + ")."
                );
            }
            return new DeadlineResolution(rr.getDueAt(), rr.getRevisionRequestId());
        }

        Instant cutoff = assignment.getLateUntil() != null ? assignment.getLateUntil() : assignment.getDueAt();
        if (cutoff != null && now.isAfter(cutoff)) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "DEADLINE_EXCEEDED",
                    "Đã quá thời hạn nhận bài nộp (" + cutoff + ")."
            );
        }
        return new DeadlineResolution(assignment.getDueAt(), null);
    }

    public Optional<RevisionRequest> findLatestUnfulfilledRevisionRequest(Long assignmentId, Long studentId) {
        List<RevisionRequest> requests =
                revisionRequestRepository.findByAssignmentIdAndStudentIdOrderByDueAtDesc(assignmentId, studentId);
        if (requests == null || requests.isEmpty()) {
            return Optional.empty();
        }
        Set<Long> fulfilledIds = submissionRepository
                .findByAssignmentIdAndStudentIdOrderByAttemptNoDesc(assignmentId, studentId)
                .stream()
                .map(Submission::getRevisionRequestId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        return requests.stream()
                .filter(rr -> rr.getRevisionRequestId() == null || !fulfilledIds.contains(rr.getRevisionRequestId()))
                .max(Comparator.comparing(RevisionRequest::getDueAt));
    }

    public TxCommitResult resolveExistingSubmissionOrThrow(Submission existing, Long requestedAssignmentId) {
        if (!Objects.equals(existing.getAssignmentId(), requestedAssignmentId)) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "CLIENT_REQUEST_ID_CONFLICT",
                    "Mã clientRequestId đã được sử dụng cho một bài tập khác."
            );
        }
        List<SubmissionFile> files =
                submissionFileRepository.findBySubmissionIdOrderByCreatedAtAsc(existing.getSubmissionId());
        Grade grade = gradeRepository.findBySubmissionId(existing.getSubmissionId()).orElse(null);
        long totalBytes = files.stream()
                .mapToLong(f -> f.getSizeBytes() != null ? f.getSizeBytes() : 0L)
                .sum();
        return new TxCommitResult(SubmissionDto.from(existing, files, grade, false), true, totalBytes);
    }

    private void registerRollbackFileCleanup(List<StagedFile> stagedFiles, List<Path> movedTargetPaths) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != TransactionSynchronization.STATUS_COMMITTED) {
                    cleanupFilesOnFailure(stagedFiles, movedTargetPaths);
                }
            }
        });
    }

    private void cleanupFilesOnFailure(List<StagedFile> stagedFiles, List<Path> movedTargetPaths) {
        for (Path moved : movedTargetPaths) {
            storageService.deleteQuietly(moved);
        }
        storageService.deleteAllQuietly(stagedFiles);
    }
}
