package com.lan.assignment.grading.service;

import com.lan.assignment.assignment.entity.Assignment;
import com.lan.assignment.assignment.repository.AssignmentRepository;
import com.lan.assignment.audit.service.AuditService;
import com.lan.assignment.auth.security.CurrentUserProvider;
import com.lan.assignment.classroom.entity.Classroom;
import com.lan.assignment.classroom.repository.ClassroomRepository;
import com.lan.assignment.common.error.ApiException;
import com.lan.assignment.grading.dto.GradeResponseDto;
import com.lan.assignment.grading.dto.UpsertGradeRequest;
import com.lan.assignment.grading.entity.Grade;
import com.lan.assignment.grading.entity.GradeStatus;
import com.lan.assignment.grading.repository.GradeRepository;
import com.lan.assignment.submission.entity.Submission;
import com.lan.assignment.submission.repository.SubmissionRepository;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Nghiep vu cham diem nhap (DRAFT) va cong bo diem (PUBLISHED) theo FC-05.01 / TC10.
 * Kiem tra chat che quyen so huu lop hoc (Classes.TeacherId == currentUser.UserId),
 * ghi AuditLogs ACCESS_DENIED khi truy cap trai phep va GRADE_PUBLISHED khi cong bo.
 */
@Service
public class GradingService {

    private static final BigDecimal MIN_SCORE = new BigDecimal("0.00");
    private static final BigDecimal MAX_SCORE = new BigDecimal("10.00");
    private static final int MAX_FEEDBACK_LENGTH = 5000;
    private static final String TARGET_SUBMISSION = "SUBMISSION";
    private static final String TARGET_GRADE = "GRADE";

    private final SubmissionRepository submissionRepository;
    private final AssignmentRepository assignmentRepository;
    private final ClassroomRepository classroomRepository;
    private final GradeRepository gradeRepository;
    private final CurrentUserProvider currentUserProvider;
    private final AuditService auditService;
    private final Clock clock;

    @Autowired
    public GradingService(
            SubmissionRepository submissionRepository,
            AssignmentRepository assignmentRepository,
            ClassroomRepository classroomRepository,
            GradeRepository gradeRepository,
            CurrentUserProvider currentUserProvider,
            AuditService auditService
    ) {
        this(
                submissionRepository,
                assignmentRepository,
                classroomRepository,
                gradeRepository,
                currentUserProvider,
                auditService,
                Clock.systemUTC()
        );
    }

    public GradingService(
            SubmissionRepository submissionRepository,
            AssignmentRepository assignmentRepository,
            ClassroomRepository classroomRepository,
            GradeRepository gradeRepository,
            CurrentUserProvider currentUserProvider,
            AuditService auditService,
            Clock clock
    ) {
        this.submissionRepository = submissionRepository;
        this.assignmentRepository = assignmentRepository;
        this.classroomRepository = classroomRepository;
        this.gradeRepository = gradeRepository;
        this.currentUserProvider = currentUserProvider;
        this.auditService = auditService;
        this.clock = (clock != null) ? clock : Clock.systemUTC();
    }

    @Transactional
    public GradeResponseDto upsertDraftGrade(
            Long submissionId,
            UpsertGradeRequest request,
            HttpServletRequest httpRequest
    ) {
        User currentUser = currentUserProvider.getCurrentUser();
        Submission submission = requireTeacherOwnedSubmission(submissionId, currentUser, httpRequest);

        if (request == null || request.score() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Điểm số không được để trống.");
        }
        BigDecimal normalizedScore = validateAndNormalizeScore(request.score());
        String feedback = validateFeedback(request.feedback());
        Instant now = Instant.now(clock);

        Grade grade = gradeRepository.findBySubmissionId(submission.getSubmissionId())
                .orElseGet(() -> new Grade(submission.getSubmissionId(), normalizedScore, feedback));
        grade.setScore(normalizedScore);
        grade.setFeedback(feedback);
        grade.setStatus(GradeStatus.DRAFT);
        grade.setPublishedAt(null);
        grade.setUpdatedAt(now);

        Grade saved = gradeRepository.save(grade);
        return GradeResponseDto.from(saved);
    }

    @Transactional
    public GradeResponseDto publishGrade(Long submissionId, HttpServletRequest httpRequest) {
        User currentUser = currentUserProvider.getCurrentUser();
        Submission submission = requireTeacherOwnedSubmission(submissionId, currentUser, httpRequest);

        Grade grade = gradeRepository.findBySubmissionId(submission.getSubmissionId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "GRADE_NOT_FOUND",
                        "Bài nộp chưa được chấm điểm nên không thể công bố."
                ));

        Instant now = Instant.now(clock);
        grade.setStatus(GradeStatus.PUBLISHED);
        grade.setPublishedAt(now);
        grade.setUpdatedAt(now);

        Grade saved = gradeRepository.save(grade);
        auditService.log(
                currentUser.getUserId(),
                AuditService.ACTION_GRADE_PUBLISHED,
                TARGET_GRADE,
                saved.getGradeId(),
                httpRequest,
                "SubmissionId=" + submission.getSubmissionId() + ", Score=" + saved.getScore()
        );
        return GradeResponseDto.from(saved);
    }

    private Submission requireTeacherOwnedSubmission(
            Long submissionId,
            User currentUser,
            HttpServletRequest httpRequest
    ) {
        if (currentUser.getRole() != UserRole.TEACHER) {
            auditService.logAccessDenied(
                    currentUser.getUserId(),
                    TARGET_SUBMISSION,
                    submissionId,
                    httpRequest,
                    "Vai trò " + currentUser.getRole() + " không được phép chấm điểm bài nộp."
            );
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "FORBIDDEN",
                    "Chỉ giảng viên phụ trách lớp học mới có quyền chấm điểm."
            );
        }

        Submission submission = submissionRepository.findById(submissionId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "SUBMISSION_NOT_FOUND",
                        "Không tìm thấy bài nộp."
                ));

        Assignment assignment = assignmentRepository.findById(submission.getAssignmentId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "ASSIGNMENT_NOT_FOUND",
                        "Không tìm thấy bài tập của bài nộp này."
                ));

        Classroom classroom = classroomRepository.findById(assignment.getClassId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "CLASS_NOT_FOUND",
                        "Không tìm thấy lớp học của bài tập này."
                ));

        if (!Objects.equals(classroom.getTeacherId(), currentUser.getUserId())) {
            auditService.logAccessDenied(
                    currentUser.getUserId(),
                    TARGET_SUBMISSION,
                    submissionId,
                    httpRequest,
                    "Giảng viên userId=" + currentUser.getUserId()
                            + " không sở hữu lớp classId=" + classroom.getClassId()
            );
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "FORBIDDEN",
                    "Bạn không có quyền chấm điểm bài nộp thuộc lớp học của giảng viên khác."
            );
        }

        return submission;
    }

    private static BigDecimal validateAndNormalizeScore(BigDecimal rawScore) {
        if (rawScore.compareTo(MIN_SCORE) < 0 || rawScore.compareTo(MAX_SCORE) > 0) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_SCORE",
                    "Điểm số phải nằm trong khoảng từ 0.00 đến 10.00."
            );
        }
        BigDecimal stripped = rawScore.stripTrailingZeros();
        if (stripped.scale() > 2) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_SCORE",
                    "Điểm số chỉ cho phép tối đa 2 chữ số thập phân."
            );
        }
        return stripped.setScale(2, RoundingMode.UNNECESSARY);
    }

    private static String validateFeedback(String feedback) {
        if (feedback == null) {
            return null;
        }
        if (feedback.length() > MAX_FEEDBACK_LENGTH) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "Nhận xét không được vượt quá " + MAX_FEEDBACK_LENGTH + " ký tự."
            );
        }
        return feedback;
    }
}
