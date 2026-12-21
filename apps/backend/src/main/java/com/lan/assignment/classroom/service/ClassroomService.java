package com.lan.assignment.classroom.service;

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
import com.lan.assignment.common.error.ApiException;
import com.lan.assignment.subject.entity.Subject;
import com.lan.assignment.subject.repository.SubjectRepository;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import com.lan.assignment.user.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Nghiep vu quan ly lop hoc & thanh vien lop (FC-02):
 * - Xem danh sach lop theo vai tro (ADMIN / TEACHER / STUDENT)
 * - Giang vien tao lop (chon mon hoac them nhanh mon moi), sinh JoinCode 8 ky tu duy nhat
 * - Luu tru lop (ARCHIVED)
 * - Sinh vien tham gia lop bang JoinCode (kich hoat lai ACTIVE neu tung bi REMOVED)
 * - Giang vien so huu lop loai sinh vien (chuyen REMOVED + ghi RemovedAt, khong xoa bai nop cu)
 */
@Service
public class ClassroomService {

    private static final String JOIN_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int JOIN_CODE_LENGTH = 8;
    private static final int MAX_JOIN_CODE_ATTEMPTS = 25;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final ClassroomRepository classroomRepository;
    private final ClassMemberRepository classMemberRepository;
    private final SubjectRepository subjectRepository;
    private final UserRepository userRepository;
    private final CurrentUserProvider currentUserProvider;
    private final AuditService auditService;

    public ClassroomService(
            ClassroomRepository classroomRepository,
            ClassMemberRepository classMemberRepository,
            SubjectRepository subjectRepository,
            UserRepository userRepository,
            CurrentUserProvider currentUserProvider,
            AuditService auditService
    ) {
        this.classroomRepository = classroomRepository;
        this.classMemberRepository = classMemberRepository;
        this.subjectRepository = subjectRepository;
        this.userRepository = userRepository;
        this.currentUserProvider = currentUserProvider;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<ClassSummaryDto> listClasses() {
        User currentUser = currentUserProvider.getCurrentUser();
        List<Classroom> classrooms;

        if (currentUser.getRole() == UserRole.ADMIN) {
            classrooms = classroomRepository.findAll();
        } else if (currentUser.getRole() == UserRole.TEACHER) {
            classrooms = classroomRepository.findByTeacherId(currentUser.getUserId());
        } else {
            List<ClassMember> activeMemberships = classMemberRepository.findByIdStudentIdAndStatus(
                    currentUser.getUserId(),
                    MemberStatus.ACTIVE
            );
            List<Long> classIds = activeMemberships.stream()
                    .map(cm -> cm.getId().getClassId())
                    .toList();
            classrooms = classIds.isEmpty() ? List.of() : classroomRepository.findAllById(classIds);
        }

        if (classrooms.isEmpty()) {
            return List.of();
        }

        Set<Long> subjectIds = classrooms.stream()
                .map(Classroom::getSubjectId)
                .collect(Collectors.toSet());
        Set<Long> teacherIds = classrooms.stream()
                .map(Classroom::getTeacherId)
                .collect(Collectors.toSet());

        Map<Long, String> subjectNames = new HashMap<>();
        subjectRepository.findAllById(subjectIds)
                .forEach(s -> subjectNames.put(s.getSubjectId(), s.getSubjectName()));

        Map<Long, String> teacherNames = new HashMap<>();
        userRepository.findAllById(teacherIds)
                .forEach(u -> teacherNames.put(u.getUserId(), u.getFullName()));

        return classrooms.stream()
                .sorted(Comparator.comparing(
                        Classroom::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())
                ))
                .map(c -> toSummaryDto(
                        c,
                        subjectNames.getOrDefault(c.getSubjectId(), "Môn học #" + c.getSubjectId()),
                        teacherNames.getOrDefault(c.getTeacherId(), "Giảng viên #" + c.getTeacherId())
                ))
                .toList();
    }

    @Transactional
    public ClassSummaryDto createClass(CreateClassRequest req, HttpServletRequest request) {
        User currentUser = currentUserProvider.getCurrentUser();
        if (currentUser.getRole() != UserRole.TEACHER) {
            auditService.logAccessDenied(
                    currentUser.getUserId(),
                    "CLASS",
                    null,
                    request,
                    "Vai trò " + currentUser.getRole() + " cố tạo lớp học"
            );
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "ACCESS_DENIED",
                    "Chỉ giảng viên mới được tạo lớp học mới."
            );
        }

        String normalizedClassName = normalizeWhitespace(req.className());
        if (normalizedClassName.isEmpty()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "Tên lớp học không được để trống."
            );
        }

        Subject subject = resolveOrCreateSubject(req.subjectId(), req.newSubjectName());
        String joinCode = generateUniqueJoinCode();
        String description = req.description() != null && !req.description().isBlank()
                ? req.description().trim()
                : null;

        Classroom classroom = new Classroom(
                currentUser.getUserId(),
                subject.getSubjectId(),
                normalizedClassName,
                description,
                joinCode
        );
        Classroom saved = classroomRepository.save(classroom);

        auditService.log(
                currentUser.getUserId(),
                "CREATE_CLASS",
                "CLASS",
                saved.getClassId(),
                request,
                "Tạo lớp '" + saved.getClassName() + "' (JoinCode=" + saved.getJoinCode() + ")"
        );

        return toSummaryDto(saved, subject.getSubjectName(), currentUser.getFullName());
    }

    @Transactional
    public ClassSummaryDto archiveClass(Long classId, HttpServletRequest request) {
        User currentUser = currentUserProvider.getCurrentUser();
        Classroom classroom = classroomRepository.findById(classId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "CLASS_NOT_FOUND",
                        "Không tìm thấy lớp học #" + classId + "."
                ));

        boolean isAdmin = currentUser.getRole() == UserRole.ADMIN;
        boolean isOwnerTeacher = currentUser.getRole() == UserRole.TEACHER
                && currentUser.getUserId().equals(classroom.getTeacherId());
        if (!isAdmin && !isOwnerTeacher) {
            auditService.logAccessDenied(
                    currentUser.getUserId(),
                    "CLASS",
                    classId,
                    request,
                    "Không có quyền lưu trữ lớp #" + classId
            );
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "ACCESS_DENIED",
                    "Chỉ giảng viên phụ trách lớp hoặc quản trị viên mới có thể lưu trữ lớp này."
            );
        }

        if (classroom.getStatus() != ClassStatus.ARCHIVED) {
            classroom.setStatus(ClassStatus.ARCHIVED);
            classroom = classroomRepository.save(classroom);
            auditService.log(
                    currentUser.getUserId(),
                    "ARCHIVE_CLASS",
                    "CLASS",
                    classId,
                    request,
                    "Lưu trữ lớp '" + classroom.getClassName() + "'"
            );
        }

        return toSummaryDto(classroom);
    }

    /**
     * Sinh vien nhap JoinCode de tham gia lop (POST /api/v1/classes/join).
     * - Neu SV tung bi REMOVED va lop van ACTIVE -> kich hoat lai ACTIVE, xoa RemovedAt.
     * - Chan lop ARCHIVED (409) va ma sai (404).
     */
    @Transactional
    public ClassSummaryDto joinClass(JoinClassRequest req, HttpServletRequest request) {
        User currentUser = currentUserProvider.getCurrentUser();
        if (currentUser.getRole() != UserRole.STUDENT) {
            auditService.logAccessDenied(
                    currentUser.getUserId(),
                    "CLASS",
                    null,
                    request,
                    "Vai trò " + currentUser.getRole() + " cố tham gia lớp bằng JoinCode"
            );
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "ACCESS_DENIED",
                    "Chỉ sinh viên mới có thể tham gia lớp học bằng mã lớp."
            );
        }

        String normalizedCode = req.joinCode() != null
                ? req.joinCode().trim().toUpperCase(Locale.ROOT)
                : "";
        if (normalizedCode.isEmpty()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "Mã tham gia lớp (JoinCode) không được để trống."
            );
        }

        Classroom classroom = classroomRepository.findByJoinCode(normalizedCode)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "CLASS_NOT_FOUND",
                        "Không tìm thấy lớp học với mã '" + normalizedCode + "'."
                ));

        if (classroom.getStatus() == ClassStatus.ARCHIVED) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "CLASS_ARCHIVED",
                    "Lớp '" + classroom.getClassName() + "' đã lưu trữ và ngừng nhận sinh viên mới."
            );
        }

        Long classId = classroom.getClassId();
        Long studentId = currentUser.getUserId();
        Optional<ClassMember> existingOpt =
                classMemberRepository.findByIdClassIdAndIdStudentId(classId, studentId);

        String auditNote;
        if (existingOpt.isEmpty()) {
            ClassMember member = new ClassMember(classId, studentId);
            member.setStatus(MemberStatus.ACTIVE);
            member.setJoinedAt(Instant.now());
            member.setRemovedAt(null);
            classMemberRepository.save(member);
            auditNote = "Tham gia lớp '" + classroom.getClassName() + "' bằng mã " + normalizedCode;
        } else {
            ClassMember existing = existingOpt.get();
            if (existing.getStatus() == MemberStatus.REMOVED) {
                existing.setStatus(MemberStatus.ACTIVE);
                existing.setJoinedAt(Instant.now());
                existing.setRemovedAt(null);
                classMemberRepository.save(existing);
                auditNote = "Kích hoạt lại thành viên ACTIVE cho lớp '" + classroom.getClassName() + "'";
            } else {
                auditNote = null; // Da la thanh vien ACTIVE, idempotent
            }
        }

        if (auditNote != null) {
            auditService.log(
                    studentId,
                    "JOIN_CLASS",
                    "CLASS",
                    classId,
                    request,
                    auditNote
            );
        }

        return toSummaryDto(classroom);
    }

    /**
     * Giang vien so huu lop loai sinh vien khoi lop (DELETE /api/v1/classes/{classId}/members/{studentId}).
     * Chi chuyen Status = REMOVED + ghi RemovedAt, tuyet doi khong xoa lich su bai nop cu.
     */
    @Transactional
    public void removeMember(Long classId, Long studentId, HttpServletRequest request) {
        User currentUser = currentUserProvider.getCurrentUser();
        Classroom classroom = classroomRepository.findById(classId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "CLASS_NOT_FOUND",
                        "Không tìm thấy lớp học #" + classId + "."
                ));

        if (currentUser.getRole() != UserRole.TEACHER
                || !currentUser.getUserId().equals(classroom.getTeacherId())) {
            auditService.logAccessDenied(
                    currentUser.getUserId(),
                    "CLASS",
                    classId,
                    request,
                    "Truy cập trái phép: loại sinh viên #" + studentId + " khỏi lớp #" + classId
            );
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "ACCESS_DENIED",
                    "Chỉ giảng viên phụ trách lớp mới có quyền loại sinh viên khỏi lớp này."
            );
        }

        ClassMember member = classMemberRepository.findByIdClassIdAndIdStudentId(classId, studentId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "MEMBER_NOT_FOUND",
                        "Sinh viên #" + studentId + " không thuộc lớp học #" + classId + "."
                ));

        if (member.getStatus() != MemberStatus.REMOVED) {
            member.setStatus(MemberStatus.REMOVED);
            member.setRemovedAt(Instant.now());
            classMemberRepository.save(member);

            auditService.log(
                    currentUser.getUserId(),
                    "REMOVE_MEMBER",
                    "CLASS",
                    classId,
                    request,
                    "Loại sinh viên #" + studentId + " khỏi lớp '" + classroom.getClassName() + "' (Status=REMOVED)"
            );
        }
    }

    private Subject resolveOrCreateSubject(Long subjectId, String newSubjectName) {
        if (newSubjectName != null && !newSubjectName.isBlank()) {
            String normalized = normalizeWhitespace(newSubjectName);
            return subjectRepository.findBySubjectName(normalized)
                    .orElseGet(() -> subjectRepository.save(new Subject(normalized)));
        }
        if (subjectId != null) {
            return subjectRepository.findById(subjectId)
                    .orElseThrow(() -> new ApiException(
                            HttpStatus.NOT_FOUND,
                            "SUBJECT_NOT_FOUND",
                            "Môn học #" + subjectId + " không tồn tại."
                    ));
        }
        throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "VALIDATION_ERROR",
                "Vui lòng chọn môn học có sẵn hoặc nhập tên môn học mới."
        );
    }

    private String generateUniqueJoinCode() {
        for (int attempt = 0; attempt < MAX_JOIN_CODE_ATTEMPTS; attempt++) {
            StringBuilder sb = new StringBuilder(JOIN_CODE_LENGTH);
            for (int i = 0; i < JOIN_CODE_LENGTH; i++) {
                sb.append(JOIN_CODE_ALPHABET.charAt(SECURE_RANDOM.nextInt(JOIN_CODE_ALPHABET.length())));
            }
            String candidate = sb.toString();
            if (!classroomRepository.existsByJoinCode(candidate)) {
                return candidate;
            }
        }
        throw new ApiException(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "JOIN_CODE_GENERATION_FAILED",
                "Không thể sinh mã tham gia lớp duy nhất. Vui lòng thử lại."
        );
    }

    private ClassSummaryDto toSummaryDto(Classroom classroom) {
        String subjectName = subjectRepository.findById(classroom.getSubjectId())
                .map(Subject::getSubjectName)
                .orElse("Môn học #" + classroom.getSubjectId());
        String teacherName = userRepository.findById(classroom.getTeacherId())
                .map(User::getFullName)
                .orElse("Giảng viên #" + classroom.getTeacherId());
        return toSummaryDto(classroom, subjectName, teacherName);
    }

    private ClassSummaryDto toSummaryDto(Classroom classroom, String subjectName, String teacherName) {
        long activeCount = classMemberRepository.countByIdClassIdAndStatus(
                classroom.getClassId(),
                MemberStatus.ACTIVE
        );
        return new ClassSummaryDto(
                classroom.getClassId(),
                classroom.getClassName(),
                subjectName,
                teacherName,
                classroom.getJoinCode(),
                classroom.getStatus().name(),
                activeCount
        );
    }

    private static String normalizeWhitespace(String input) {
        if (input == null) {
            return "";
        }
        return input.trim().replaceAll("\\s+", " ");
    }
}
