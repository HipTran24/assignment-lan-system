package com.lan.assignment.user.service;

import com.lan.assignment.audit.service.AuditService;
import com.lan.assignment.auth.security.CurrentUserProvider;
import com.lan.assignment.auth.security.SessionInvalidationService;
import com.lan.assignment.classroom.entity.ClassMember;
import com.lan.assignment.classroom.entity.ClassStatus;
import com.lan.assignment.classroom.entity.Classroom;
import com.lan.assignment.classroom.entity.MemberStatus;
import com.lan.assignment.classroom.repository.ClassMemberRepository;
import com.lan.assignment.classroom.repository.ClassroomRepository;
import com.lan.assignment.common.error.ApiException;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import com.lan.assignment.user.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class AdminUserService {

    public static final String ACTION_IMPORT_STUDENTS = "IMPORT_STUDENTS";
    private static final String DEFAULT_STAFF_PASSWORD = "Demo@123";
    private static final int MAX_BULK_IMPORT_ROWS = 500;

    private static final Pattern ASCII_USERNAME_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{2,50}$");
    private static final Pattern STUDENT_CODE_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{3,20}$");
    private static final Pattern ROW_INDEX_PATTERN = Pattern.compile("^\\d{1,3}$");
    private static final Set<String> HEADER_TOKENS = Set.of(
            "mssv", "masv", "ma sv", "mã sv", "mã sinh viên", "ma sinh vien",
            "studentcode", "student_code", "student id", "username", "stt"
    );

    public record AdminUserSummaryDto(
            Long userId,
            String username,
            String fullName,
            String role,
            String studentCode,
            String email,
            boolean active,
            boolean locked
    ) {
    }

    public record CreateUserRequest(
            String role,
            String fullName,
            String username,
            String studentCode,
            String email,
            String password,
            Long classId
    ) {
    }

    public record CreateUserResponse(
            AdminUserSummaryDto user,
            String initialPassword,
            boolean enrolledToClass
    ) {
    }

    public record BulkImportStudentsRequest(
            String rawText,
            Long classId
    ) {
    }

    public record BulkImportStudentsResponse(
            int totalParsed,
            int createdCount,
            int existingCount,
            int enrolledToClassCount,
            List<String> invalidLines,
            List<AdminUserSummaryDto> createdStudents
    ) {
    }

    public record UpdateUserStatusRequest(
            Boolean active
    ) {
    }

    public record AdminResetPasswordRequest(
            String newPassword
    ) {
    }

    public record ResetPasswordResponse(
            AdminUserSummaryDto user,
            String newPassword
    ) {
    }

    public record ParsedStudentRow(
            String studentCode,
            String fullName,
            String email
    ) {
    }

    private final UserRepository userRepository;
    private final ClassroomRepository classroomRepository;
    private final ClassMemberRepository classMemberRepository;
    private final PasswordEncoder passwordEncoder;
    private final CurrentUserProvider currentUserProvider;
    private final SessionInvalidationService sessionInvalidationService;
    private final AuditService auditService;

    public AdminUserService(
            UserRepository userRepository,
            ClassroomRepository classroomRepository,
            ClassMemberRepository classMemberRepository,
            PasswordEncoder passwordEncoder,
            CurrentUserProvider currentUserProvider,
            SessionInvalidationService sessionInvalidationService,
            AuditService auditService
    ) {
        this.userRepository = userRepository;
        this.classroomRepository = classroomRepository;
        this.classMemberRepository = classMemberRepository;
        this.passwordEncoder = passwordEncoder;
        this.currentUserProvider = currentUserProvider;
        this.sessionInvalidationService = sessionInvalidationService;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<AdminUserSummaryDto> listUsers() {
        Instant now = Instant.now();
        return userRepository.findAll(Sort.by(Sort.Direction.ASC, "userId"))
                .stream()
                .map(u -> toDto(u, now))
                .toList();
    }

    @Transactional
    public CreateUserResponse createUser(CreateUserRequest req, HttpServletRequest httpRequest) {
        User actor = currentUserProvider.getCurrentUser();
        if (req == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Dữ liệu tạo tài khoản không hợp lệ.");
        }

        UserRole role = parseCreatableRole(req.role());
        String fullName = normalizeWhitespace(req.fullName());
        if (fullName.isEmpty() || fullName.length() > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "Họ và tên không được để trống (tối đa 100 ký tự).");
        }

        String email = normalizeOptionalEmail(req.email());
        String studentCode = null;
        String username;
        String rawPassword = req.password() != null ? req.password().trim() : "";

        if (role == UserRole.STUDENT) {
            studentCode = req.studentCode() != null ? req.studentCode().trim() : "";
            if (studentCode.isEmpty() && req.username() != null) {
                studentCode = req.username().trim();
            }
            if (!STUDENT_CODE_PATTERN.matcher(studentCode).matches()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                        "Mã số sinh viên phải gồm 3–20 ký tự chữ hoặc số (không dấu, không khoảng trắng).");
            }
            String candidateUsername = (req.username() != null && !req.username().trim().isEmpty())
                    ? req.username().trim()
                    : studentCode;
            validateAsciiUsername(candidateUsername);
            username = candidateUsername;
            if (rawPassword.isEmpty()) {
                rawPassword = studentCode;
            }
            if (userRepository.findByStudentCode(studentCode).isPresent()) {
                throw new ApiException(HttpStatus.CONFLICT, "STUDENT_CODE_EXISTS",
                        "Mã số sinh viên '" + studentCode + "' đã tồn tại trong hệ thống.");
            }
        } else {
            username = req.username() != null ? req.username().trim() : "";
            validateAsciiUsername(username);
            if (rawPassword.isEmpty()) {
                rawPassword = DEFAULT_STAFF_PASSWORD;
            }
        }

        validatePasswordLength(rawPassword);

        if (userRepository.existsByUsername(username)) {
            throw new ApiException(HttpStatus.CONFLICT, "USERNAME_EXISTS",
                    "Tên đăng nhập '" + username + "' đã tồn tại trong hệ thống.");
        }

        Classroom targetClass = resolveOptionalActiveClass(req.classId());

        String passwordHash = passwordEncoder.encode(rawPassword);
        User created = new User(username, passwordHash, fullName, role, studentCode, email);
        created.setIsActive(Boolean.TRUE);
        created.setMustChangePassword(Boolean.FALSE);
        created.setFailedLoginCount(0);
        created = userRepository.save(created);

        boolean enrolled = false;
        if (role == UserRole.STUDENT && targetClass != null) {
            enrolled = enrollStudentIfNeeded(targetClass.getClassId(), created.getUserId());
        }

        auditService.log(
                actor.getUserId(),
                AuditService.ACTION_CREATE_USER,
                "USER",
                created.getUserId(),
                httpRequest,
                "Tạo tài khoản " + role.name() + " '" + created.getUsername() + "' (" + created.getFullName() + ")"
        );

        return new CreateUserResponse(toDto(created, Instant.now()), rawPassword, enrolled);
    }

    @Transactional
    public BulkImportStudentsResponse importStudentsFromFile(
            MultipartFile file,
            Long classId,
            HttpServletRequest httpRequest
    ) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_IMPORT_FILE",
                    "Tệp tải lên đang trống. Vui lòng chọn tệp .xlsx, .csv hoặc .txt hợp lệ.");
        }
        String originalName = file.getOriginalFilename() != null
                ? file.getOriginalFilename().trim().toLowerCase(Locale.ROOT)
                : "";
        if (originalName.endsWith(".xls")) {
            throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_XLS_LEGACY",
                    "Định dạng Excel cũ (.xls) không được hỗ trợ. Vui lòng lưu tệp dưới dạng .xlsx hoặc .csv.");
        }

        String extractedText;
        try {
            boolean isXlsx = originalName.endsWith(".xlsx")
                    || "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                    .equalsIgnoreCase(file.getContentType());
            if (!isXlsx) {
                byte[] bytes = file.getBytes();
                if (bytes.length >= 4 && bytes[0] == 0x50 && bytes[1] == 0x4B && bytes[2] == 0x03 && bytes[3] == 0x04) {
                    isXlsx = true;
                } else {
                    extractedText = new String(bytes, StandardCharsets.UTF_8);
                    return importStudents(new BulkImportStudentsRequest(extractedText, classId), httpRequest);
                }
            }
            try (InputStream in = file.getInputStream()) {
                extractedText = XlsxRosterParser.parseXlsxToTsv(in);
            }
        } catch (ApiException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_READ_ERROR",
                    "Không thể đọc nội dung tệp danh sách sinh viên.");
        }

        return importStudents(new BulkImportStudentsRequest(extractedText, classId), httpRequest);
    }

    @Transactional
    public BulkImportStudentsResponse importStudents(BulkImportStudentsRequest req, HttpServletRequest httpRequest) {
        User actor = currentUserProvider.getCurrentUser();
        if (req == null || req.rawText() == null || req.rawText().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_IMPORT_LIST",
                    "Vui lòng dán danh sách sinh viên hoặc chọn tệp CSV/TXT.");
        }

        Classroom targetClass = resolveOptionalActiveClass(req.classId());

        List<String> invalidLines = new ArrayList<>();
        Map<String, ParsedStudentRow> uniqueByCode = new LinkedHashMap<>();

        String cleanedText = req.rawText().replace("\uFEFF", "");
        String[] rawLines = cleanedText.split("\\r?\\n");

        for (int idx = 0; idx < rawLines.length; idx++) {
            String line = rawLines[idx].trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (isHeaderLine(line)) {
                continue;
            }
            Optional<ParsedStudentRow> parsed = parseSingleStudentLine(line);
            if (parsed.isEmpty()) {
                invalidLines.add("Dòng " + (idx + 1) + ": " + (line.length() > 80 ? line.substring(0, 80) + "…" : line));
                continue;
            }
            ParsedStudentRow row = parsed.get();
            uniqueByCode.putIfAbsent(row.studentCode().toLowerCase(Locale.ROOT), row);
        }

        if (uniqueByCode.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_IMPORT_LIST",
                    "Không tìm thấy dòng sinh viên hợp lệ nào. Định dạng hỗ trợ: 'MSSV   Họ và tên' hoặc 'MSSV   Họ đệm   Tên'.");
        }
        if (uniqueByCode.size() > MAX_BULK_IMPORT_ROWS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IMPORT_LIMIT_EXCEEDED",
                    "Mỗi lần nhập tối đa " + MAX_BULK_IMPORT_ROWS + " sinh viên (hiện có " + uniqueByCode.size() + " dòng).");
        }

        // Map existing users by lowercase username & studentCode in 1 query
        List<User> allExisting = userRepository.findAll();
        Map<String, User> existingByKey = new LinkedHashMap<>();
        for (User u : allExisting) {
            if (u.getUsername() != null) {
                existingByKey.put(u.getUsername().toLowerCase(Locale.ROOT), u);
            }
            if (u.getStudentCode() != null) {
                existingByKey.put(u.getStudentCode().toLowerCase(Locale.ROOT), u);
            }
        }

        List<ParsedStudentRow> toCreateRows = new ArrayList<>();
        List<User> alreadyExistingStudents = new ArrayList<>();

        for (ParsedStudentRow row : uniqueByCode.values()) {
            User existing = existingByKey.get(row.studentCode().toLowerCase(Locale.ROOT));
            if (existing != null) {
                if (existing.getRole() == UserRole.STUDENT) {
                    alreadyExistingStudents.add(existing);
                }
            } else {
                toCreateRows.add(row);
            }
        }

        // Hash BCrypt passwords in parallel so 40-100 students finish in < 0.5s
        Map<String, String> hashesByCode = toCreateRows.parallelStream()
                .collect(Collectors.toConcurrentMap(
                        ParsedStudentRow::studentCode,
                        r -> passwordEncoder.encode(r.studentCode())
                ));

        List<User> newEntities = new ArrayList<>(toCreateRows.size());
        for (ParsedStudentRow row : toCreateRows) {
            User entity = new User(
                    row.studentCode(),
                    hashesByCode.get(row.studentCode()),
                    row.fullName(),
                    UserRole.STUDENT,
                    row.studentCode(),
                    row.email()
            );
            entity.setIsActive(Boolean.TRUE);
            entity.setMustChangePassword(Boolean.FALSE);
            entity.setFailedLoginCount(0);
            newEntities.add(entity);
        }

        List<User> savedUsers = newEntities.isEmpty() ? List.of() : userRepository.saveAll(newEntities);

        int enrolledCount = 0;
        if (targetClass != null) {
            Long cid = targetClass.getClassId();
            for (User u : savedUsers) {
                if (enrollStudentIfNeeded(cid, u.getUserId())) {
                    enrolledCount++;
                }
            }
            for (User u : alreadyExistingStudents) {
                if (enrollStudentIfNeeded(cid, u.getUserId())) {
                    enrolledCount++;
                }
            }
        }

        Instant now = Instant.now();
        List<AdminUserSummaryDto> createdDtos = savedUsers.stream()
                .map(u -> toDto(u, now))
                .toList();

        auditService.log(
                actor.getUserId(),
                ACTION_IMPORT_STUDENTS,
                targetClass != null ? "CLASS" : "USER",
                targetClass != null ? targetClass.getClassId() : null,
                httpRequest,
                "Nhập danh sách sinh viên: tạo mới=" + savedUsers.size()
                        + ", đã tồn tại=" + (uniqueByCode.size() - toCreateRows.size())
                        + (targetClass != null ? (", thêm vào lớp #" + targetClass.getClassId() + "=" + enrolledCount) : "")
        );

        return new BulkImportStudentsResponse(
                uniqueByCode.size(),
                savedUsers.size(),
                uniqueByCode.size() - toCreateRows.size(),
                enrolledCount,
                invalidLines,
                createdDtos
        );
    }

    @Transactional
    public AdminUserSummaryDto updateUserStatus(Long targetUserId, UpdateUserStatusRequest req, HttpServletRequest httpRequest) {
        User actor = currentUserProvider.getCurrentUser();
        if (req == null || req.active() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Thiếu trạng thái kích hoạt 'active'.");
        }

        User target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND",
                        "Không tìm thấy tài khoản #" + targetUserId + "."));

        boolean makeActive = req.active();
        if (!makeActive) {
            if (actor.getUserId().equals(target.getUserId())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "CANNOT_LOCK_SELF",
                        "Không thể tự khóa tài khoản đang đăng nhập.");
            }
            if (target.getRole() == UserRole.ADMIN && Boolean.TRUE.equals(target.getIsActive())) {
                long activeAdmins = userRepository.countByRoleAndIsActiveTrue(UserRole.ADMIN);
                if (activeAdmins <= 1) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "LAST_ADMIN_PROTECTED",
                            "Không thể khóa tài khoản quản trị viên hoạt động cuối cùng.");
                }
            }
            target.setIsActive(Boolean.FALSE);
            userRepository.save(target);
            sessionInvalidationService.invalidateAllUserSessions(target.getUserId());
            auditService.log(
                    actor.getUserId(),
                    AuditService.ACTION_LOCK_USER,
                    "USER",
                    target.getUserId(),
                    httpRequest,
                    "Khóa tài khoản '" + target.getUsername() + "'"
            );
        } else {
            target.setIsActive(Boolean.TRUE);
            target.setFailedLoginCount(0);
            target.setLockedUntil(null);
            userRepository.save(target);
            auditService.log(
                    actor.getUserId(),
                    AuditService.ACTION_UNLOCK_USER,
                    "USER",
                    target.getUserId(),
                    httpRequest,
                    "Mở khóa tài khoản '" + target.getUsername() + "'"
            );
        }

        return toDto(target, Instant.now());
    }

    @Transactional
    public ResetPasswordResponse resetPassword(Long targetUserId, AdminResetPasswordRequest req, HttpServletRequest httpRequest) {
        User actor = currentUserProvider.getCurrentUser();
        User target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND",
                        "Không tìm thấy tài khoản #" + targetUserId + "."));

        String requested = (req != null && req.newPassword() != null) ? req.newPassword().trim() : "";
        String effectivePassword;
        if (requested.isEmpty()) {
            if (target.getRole() == UserRole.STUDENT
                    && target.getStudentCode() != null
                    && !target.getStudentCode().isBlank()) {
                effectivePassword = target.getStudentCode().trim();
            } else {
                effectivePassword = DEFAULT_STAFF_PASSWORD;
            }
        } else {
            validatePasswordLength(requested);
            effectivePassword = requested;
        }

        target.setPasswordHash(passwordEncoder.encode(effectivePassword));
        target.setFailedLoginCount(0);
        target.setLockedUntil(null);
        target.setMustChangePassword(Boolean.FALSE);
        userRepository.save(target);

        if (!actor.getUserId().equals(target.getUserId())) {
            sessionInvalidationService.invalidateAllUserSessions(target.getUserId());
        }

        auditService.log(
                actor.getUserId(),
                AuditService.ACTION_RESET_PASSWORD,
                "USER",
                target.getUserId(),
                httpRequest,
                "Đặt lại mật khẩu cho tài khoản '" + target.getUsername() + "'"
        );

        return new ResetPasswordResponse(toDto(target, Instant.now()), effectivePassword);
    }

    public static Optional<ParsedStudentRow> parseSingleStudentLine(String rawLine) {
        if (rawLine == null) {
            return Optional.empty();
        }
        String line = rawLine.trim();
        if (line.isEmpty()) {
            return Optional.empty();
        }

        String[] rawTokens;
        if (line.contains("\t")) {
            rawTokens = line.split("\\t+");
        } else if (line.contains(";")) {
            rawTokens = line.split(";");
        } else if (line.contains(",")) {
            rawTokens = line.split(",");
        } else {
            String[] ws = line.split("\\s+", 2);
            if (ws.length < 2) {
                return Optional.empty();
            }
            rawTokens = ws;
        }

        List<String> tokens = new ArrayList<>(rawTokens.length);
        for (String t : rawTokens) {
            String cleaned = stripCsvQuotes(t).trim();
            if (!cleaned.isEmpty()) {
                tokens.add(cleaned);
            }
        }
        if (tokens.size() < 2) {
            return Optional.empty();
        }

        int codeIdx = 0;
        if (tokens.size() >= 3
                && ROW_INDEX_PATTERN.matcher(tokens.get(0)).matches()
                && looksLikeStudentCode(tokens.get(1))) {
            codeIdx = 1;
        }

        String code = tokens.get(codeIdx);
        if (!looksLikeStudentCode(code) || !ASCII_USERNAME_PATTERN.matcher(code).matches()) {
            return Optional.empty();
        }

        String email = null;
        List<String> nameParts = new ArrayList<>();
        for (int i = codeIdx + 1; i < tokens.size(); i++) {
            String part = tokens.get(i);
            if (email == null && part.contains("@") && !part.contains(" ") && part.length() <= 120) {
                email = part;
            } else {
                nameParts.add(part);
            }
        }

        String fullName = normalizeWhitespace(String.join(" ", nameParts));
        if (fullName.isEmpty() || fullName.length() > 100) {
            return Optional.empty();
        }

        return Optional.of(new ParsedStudentRow(code, fullName, email));
    }

    private static boolean isHeaderLine(String line) {
        String[] parts = line.split("[\\t,;]+");
        if (parts.length == 0) {
            return false;
        }
        String first = stripCsvQuotes(parts[0]).trim().toLowerCase(Locale.ROOT);
        if (HEADER_TOKENS.contains(first)) {
            if ("stt".equals(first) && parts.length >= 2) {
                String second = stripCsvQuotes(parts[1]).trim().toLowerCase(Locale.ROOT);
                return HEADER_TOKENS.contains(second) || !looksLikeStudentCode(stripCsvQuotes(parts[1]).trim());
            }
            return true;
        }
        return false;
    }

    private static boolean looksLikeStudentCode(String token) {
        if (token == null || !STUDENT_CODE_PATTERN.matcher(token).matches()) {
            return false;
        }
        int digits = 0;
        for (int i = 0; i < token.length(); i++) {
            if (Character.isDigit(token.charAt(i))) {
                digits++;
            }
        }
        return digits >= 3;
    }

    private static String stripCsvQuotes(String value) {
        if (value == null) {
            return "";
        }
        String s = value.trim();
        if (s.length() >= 2 && ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'")))) {
            return s.substring(1, s.length() - 1).replace("\"\"", "\"");
        }
        return s;
    }

    private Classroom resolveOptionalActiveClass(Long classId) {
        if (classId == null) {
            return null;
        }
        Classroom classroom = classroomRepository.findById(classId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CLASS_NOT_FOUND",
                        "Không tìm thấy lớp học #" + classId + "."));
        if (classroom.getStatus() == ClassStatus.ARCHIVED) {
            throw new ApiException(HttpStatus.CONFLICT, "CLASS_ARCHIVED",
                    "Lớp học đã lưu trữ, không thể thêm sinh viên mới.");
        }
        return classroom;
    }

    private boolean enrollStudentIfNeeded(Long classId, Long studentId) {
        Optional<ClassMember> existing = classMemberRepository.findByIdClassIdAndIdStudentId(classId, studentId);
        if (existing.isPresent()) {
            ClassMember member = existing.get();
            if (member.getStatus() == MemberStatus.ACTIVE) {
                return false;
            }
            member.setStatus(MemberStatus.ACTIVE);
            member.setRemovedAt(null);
            member.setJoinedAt(Instant.now());
            classMemberRepository.save(member);
            return true;
        }
        ClassMember member = new ClassMember(classId, studentId);
        member.setStatus(MemberStatus.ACTIVE);
        member.setJoinedAt(Instant.now());
        classMemberRepository.save(member);
        return true;
    }

    private static UserRole parseCreatableRole(String rawRole) {
        if (rawRole == null || rawRole.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Vui lòng chọn vai trò tài khoản.");
        }
        String upper = rawRole.trim().toUpperCase(Locale.ROOT);
        if ("TEACHER".equals(upper)) {
            return UserRole.TEACHER;
        }
        if ("STUDENT".equals(upper)) {
            return UserRole.STUDENT;
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                "Chỉ hỗ trợ tạo tài khoản Giảng viên hoặc Sinh viên.");
    }

    private static void validateAsciiUsername(String username) {
        if (username == null || !ASCII_USERNAME_PATTERN.matcher(username).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "Tên đăng nhập phải gồm 2–50 ký tự không dấu (chữ, số, '.', '_', '-').");
        }
    }

    private static void validatePasswordLength(String password) {
        if (password == null || password.length() < 4 || password.length() > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "Mật khẩu phải từ 4 đến 100 ký tự.");
        }
    }

    private static String normalizeOptionalEmail(String email) {
        if (email == null) {
            return null;
        }
        String trimmed = email.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 120 || !trimmed.contains("@")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Địa chỉ email không hợp lệ.");
        }
        return trimmed;
    }

    private static String normalizeWhitespace(String input) {
        if (input == null) {
            return "";
        }
        return input.trim().replaceAll("\\s+", " ");
    }

    private static AdminUserSummaryDto toDto(User u, Instant now) {
        boolean active = Boolean.TRUE.equals(u.getIsActive());
        boolean tempLocked = u.getLockedUntil() != null && u.getLockedUntil().isAfter(now);
        return new AdminUserSummaryDto(
                u.getUserId(),
                u.getUsername(),
                u.getFullName(),
                u.getRole().name(),
                u.getStudentCode(),
                u.getEmail(),
                active,
                !active || tempLocked
        );
    }
}
