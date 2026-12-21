package com.lan.assignment.grading.service;

import com.lan.assignment.assignment.entity.Assignment;
import com.lan.assignment.assignment.repository.AssignmentRepository;
import com.lan.assignment.audit.service.AuditService;
import com.lan.assignment.auth.security.CurrentUserProvider;
import com.lan.assignment.classroom.entity.ClassMember;
import com.lan.assignment.classroom.entity.Classroom;
import com.lan.assignment.classroom.entity.MemberStatus;
import com.lan.assignment.classroom.repository.ClassMemberRepository;
import com.lan.assignment.classroom.repository.ClassroomRepository;
import com.lan.assignment.common.error.ApiException;
import com.lan.assignment.common.network.HttpDownloadHelper;
import com.lan.assignment.common.storage.StorageService;
import com.lan.assignment.grading.entity.Grade;
import com.lan.assignment.grading.entity.GradeStatus;
import com.lan.assignment.grading.repository.GradeRepository;
import com.lan.assignment.submission.entity.Submission;
import com.lan.assignment.submission.entity.SubmissionFile;
import com.lan.assignment.submission.repository.SubmissionFileRepository;
import com.lan.assignment.submission.repository.SubmissionRepository;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Dich vu xuat du lieu theo luong (streaming, tach pha DB khoi I/O mang) theo FC-05.02, TC11, TC16:
 * <ul>
 *   <li>{@code type=grades}: CSV kem UTF-8 BOM (EF BB BF), chong Formula Injection ({@code =, +, -, @, \t, \r}),
 *       1 dong/thanh vien theo {@code AttemptNo} lon nhat kem {@code LatestPublishedScore}.</li>
 *   <li>{@code type=files}: ZIP nen theo luong {@code Transfer-Encoding: chunked} (khong set {@code Content-Length}),
 *       {@code Deflater.BEST_SPEED}, dat ten {@code {StudentCode}_{FullNameAsciiNoSign}/{SanitizedName}} va
 *       tu dong danh so {@code (2)}, {@code (3)} khi trung ten tep.</li>
 * </ul>
 */
@Service
public class AssignmentExportService {

    public static final String EXPORT_TYPE_GRADES = "grades";
    public static final String EXPORT_TYPE_FILES = "files";
    public static final int ZIP_COMPRESSION_LEVEL = Deflater.BEST_SPEED;

    public static final List<String> CSV_HEADERS = List.of(
            "StudentCode",
            "FullName",
            "MemberStatus",
            "SubmissionStatus",
            "AttemptNo",
            "SubmittedAt",
            "IsLate",
            "Score",
            "GradeStatus",
            "LatestPublishedScore",
            "Feedback"
    );

    private static final byte[] UTF8_BOM = new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
    private static final String NOSNIFF_HEADER = "X-Content-Type-Options";
    private static final String NOSNIFF_VALUE = "nosniff";
    private static final String TARGET_ASSIGNMENT = "ASSIGNMENT";
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern NON_ASCII_ALNUM = Pattern.compile("[^A-Za-z0-9]+");

    private final AssignmentRepository assignmentRepository;
    private final ClassroomRepository classroomRepository;
    private final ClassMemberRepository classMemberRepository;
    private final UserRepositoryAdapter userLookup;
    private final SubmissionRepository submissionRepository;
    private final SubmissionFileRepository submissionFileRepository;
    private final GradeRepository gradeRepository;
    private final StorageService storageService;
    private final CurrentUserProvider currentUserProvider;
    private final AuditService auditService;

    public AssignmentExportService(
            AssignmentRepository assignmentRepository,
            ClassroomRepository classroomRepository,
            ClassMemberRepository classMemberRepository,
            com.lan.assignment.user.repository.UserRepository userRepository,
            SubmissionRepository submissionRepository,
            SubmissionFileRepository submissionFileRepository,
            GradeRepository gradeRepository,
            StorageService storageService,
            CurrentUserProvider currentUserProvider,
            AuditService auditService
    ) {
        this.assignmentRepository = assignmentRepository;
        this.classroomRepository = classroomRepository;
        this.classMemberRepository = classMemberRepository;
        this.userLookup = ids -> ids.isEmpty() ? Collections.emptyList() : userRepository.findAllById(ids);
        this.submissionRepository = submissionRepository;
        this.submissionFileRepository = submissionFileRepository;
        this.gradeRepository = gradeRepository;
        this.storageService = storageService;
        this.currentUserProvider = currentUserProvider;
        this.auditService = auditService;
    }

    public void exportAssignment(
            Long assignmentId,
            String type,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        User currentUser = currentUserProvider.getCurrentUser();
        Assignment assignment = requireTeacherOwnedAssignment(assignmentId, currentUser, request);

        if (EXPORT_TYPE_GRADES.equals(type)) {
            streamGradesCsv(assignment, response);
        } else if (EXPORT_TYPE_FILES.equals(type)) {
            streamSubmissionsZip(assignment, response);
        } else {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_EXPORT_TYPE",
                    "Tham số type không hợp lệ (chỉ chấp nhận 'grades' hoặc 'files')."
            );
        }
    }

    /**
     * Chong CSV Formula Injection (FC-05.02 / TC11): moi o chuoi bat dau (hoac ky tu khac dau cach dau tien)
     * bang {@code =}, {@code +}, {@code -}, {@code @}, {@code \t}, hoac {@code \r} deu duoc tien to dau nhay don {@code '}.
     */
    public static String sanitizeCsvCell(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        if (isFormulaTrigger(value.charAt(0))) {
            return "'" + value;
        }
        int idx = 0;
        while (idx < value.length() && value.charAt(idx) == ' ') {
            idx++;
        }
        if (idx < value.length() && isFormulaTrigger(value.charAt(idx))) {
            return "'" + value;
        }
        return value;
    }

    /**
     * Bo dau tieng Viet (gom đ -> d, Đ -> D) va thay moi chuoi ky tu khong phai chu-so ASCII bang '_'.
     */
    public static String toAsciiNoSignToken(String raw, String fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String replacedD = raw.replace('đ', 'd').replace('Đ', 'D');
        String decomposed = Normalizer.normalize(replacedD, Normalizer.Form.NFD);
        String stripped = COMBINING_MARKS.matcher(decomposed).replaceAll("");
        String alnumUnderscore = NON_ASCII_ALNUM.matcher(stripped).replaceAll("_");
        String trimmed = trimUnderscores(alnumUnderscore);
        return trimmed.isEmpty() ? fallback : trimmed;
    }

    public static String buildStudentFolderName(String studentCode, String fullName, Long studentId) {
        String safeCode = toAsciiNoSignToken(studentCode, "SV" + (studentId != null ? studentId : "0"));
        String safeName = toAsciiNoSignToken(fullName, "Student");
        return safeCode + "_" + safeName;
    }

    public static String sanitizeZipEntryFilename(String originalName) {
        if (originalName == null || originalName.isBlank()) {
            return "file";
        }
        int lastSep = Math.max(originalName.lastIndexOf('/'), originalName.lastIndexOf('\\'));
        String baseName = (lastSep >= 0) ? originalName.substring(lastSep + 1) : originalName;
        baseName = baseName.trim();
        if (baseName.isEmpty()) {
            return "file";
        }

        int dot = baseName.lastIndexOf('.');
        if (dot > 0 && dot < baseName.length() - 1) {
            String stem = toAsciiNoSignToken(baseName.substring(0, dot), "file");
            String ext = toAsciiNoSignToken(baseName.substring(dot + 1), "");
            return ext.isEmpty() ? stem : (stem + "." + ext);
        }
        return toAsciiNoSignToken(baseName, "file");
    }

    public static String deduplicateFilename(String sanitizedName, Set<String> usedLowercaseNames) {
        String lower = sanitizedName.toLowerCase(Locale.ROOT);
        if (usedLowercaseNames.add(lower)) {
            return sanitizedName;
        }
        int dot = sanitizedName.lastIndexOf('.');
        String stem = (dot > 0) ? sanitizedName.substring(0, dot) : sanitizedName;
        String extWithDot = (dot > 0) ? sanitizedName.substring(dot) : "";
        int counter = 2;
        while (true) {
            String candidate = stem + "(" + counter + ")" + extWithDot;
            if (usedLowercaseNames.add(candidate.toLowerCase(Locale.ROOT))) {
                return candidate;
            }
            counter++;
        }
    }

    protected ZipOutputStream createZipOutputStream(OutputStream out) {
        ZipOutputStream zipOut = new ZipOutputStream(out, StandardCharsets.UTF_8);
        zipOut.setLevel(ZIP_COMPRESSION_LEVEL);
        return zipOut;
    }

    private void streamGradesCsv(Assignment assignment, HttpServletResponse response) throws IOException {
        List<CsvGradeRow> rows = collectCsvGradeRows(assignment);

        String filename = "grades_assignment_" + assignment.getAssignmentId() + ".csv";
        response.setStatus(HttpServletResponse.SC_OK);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, HttpDownloadHelper.buildContentDisposition(filename));
        response.setHeader(NOSNIFF_HEADER, NOSNIFF_VALUE);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");

        OutputStream out = response.getOutputStream();
        out.write(UTF8_BOM);

        OutputStreamWriter writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
        CSVPrinter csvPrinter = new CSVPrinter(writer, CSVFormat.DEFAULT);
        csvPrinter.printRecord(CSV_HEADERS);
        for (CsvGradeRow row : rows) {
            csvPrinter.printRecord(
                    row.studentCode(),
                    row.fullName(),
                    row.memberStatus(),
                    row.submissionStatus(),
                    row.attemptNo(),
                    row.submittedAt(),
                    row.isLate(),
                    row.score(),
                    row.gradeStatus(),
                    row.latestPublishedScore(),
                    row.feedback()
            );
        }
        csvPrinter.flush();
        writer.flush();
        out.flush();
    }

    private List<CsvGradeRow> collectCsvGradeRows(Assignment assignment) {
        Long classId = assignment.getClassId();
        Map<Long, ClassMember> membersByStudentId = new LinkedHashMap<>();
        for (ClassMember cm : classMemberRepository.findByIdClassIdAndStatus(classId, MemberStatus.ACTIVE)) {
            if (cm != null && cm.getId() != null && cm.getId().getStudentId() != null) {
                membersByStudentId.put(cm.getId().getStudentId(), cm);
            }
        }
        for (ClassMember cm : classMemberRepository.findByIdClassIdAndStatus(classId, MemberStatus.REMOVED)) {
            if (cm != null && cm.getId() != null && cm.getId().getStudentId() != null) {
                membersByStudentId.putIfAbsent(cm.getId().getStudentId(), cm);
            }
        }

        if (membersByStudentId.isEmpty()) {
            return Collections.emptyList();
        }

        Map<Long, User> usersById = new HashMap<>();
        for (User user : userLookup.findAllById(new ArrayList<>(membersByStudentId.keySet()))) {
            if (user != null && user.getUserId() != null) {
                usersById.put(user.getUserId(), user);
            }
        }

        List<Submission> allSubmissions =
                submissionRepository.findByAssignmentIdOrderByStudentIdAscAttemptNoDesc(assignment.getAssignmentId());
        Map<Long, List<Submission>> submissionsByStudent = new HashMap<>();
        List<Long> allSubmissionIds = new ArrayList<>(allSubmissions.size());
        for (Submission sub : allSubmissions) {
            if (sub != null && sub.getStudentId() != null && sub.getSubmissionId() != null) {
                submissionsByStudent.computeIfAbsent(sub.getStudentId(), k -> new ArrayList<>()).add(sub);
                allSubmissionIds.add(sub.getSubmissionId());
            }
        }
        for (List<Submission> studentSubs : submissionsByStudent.values()) {
            studentSubs.sort(Comparator.comparing(
                    Submission::getAttemptNo,
                    Comparator.nullsLast(Comparator.reverseOrder())
            ));
        }

        Map<Long, Grade> gradesBySubmissionId = new HashMap<>();
        if (!allSubmissionIds.isEmpty()) {
            for (Grade grade : gradeRepository.findBySubmissionIdIn(allSubmissionIds)) {
                if (grade != null && grade.getSubmissionId() != null) {
                    gradesBySubmissionId.put(grade.getSubmissionId(), grade);
                }
            }
        }

        List<MemberContext> sortedMembers = new ArrayList<>(membersByStudentId.size());
        for (Map.Entry<Long, ClassMember> entry : membersByStudentId.entrySet()) {
            Long studentId = entry.getKey();
            ClassMember member = entry.getValue();
            User user = usersById.get(studentId);
            String rawStudentCode = (user != null && user.getStudentCode() != null) ? user.getStudentCode() : "";
            String rawFullName = (user != null && user.getFullName() != null) ? user.getFullName() : "";
            sortedMembers.add(new MemberContext(studentId, member, rawStudentCode, rawFullName));
        }
        sortedMembers.sort(Comparator
                .comparing(MemberContext::rawStudentCode)
                .thenComparing(MemberContext::studentId));

        List<CsvGradeRow> rows = new ArrayList<>(sortedMembers.size());
        for (MemberContext ctx : sortedMembers) {
            String safeStudentCode = sanitizeCsvCell(ctx.rawStudentCode());
            String safeFullName = sanitizeCsvCell(ctx.rawFullName());
            String memberStatus = ctx.member().getStatus() != null ? ctx.member().getStatus().name() : "";

            List<Submission> studentSubs = submissionsByStudent.get(ctx.studentId());
            if (studentSubs == null || studentSubs.isEmpty()) {
                rows.add(new CsvGradeRow(
                        safeStudentCode,
                        safeFullName,
                        memberStatus,
                        "NOT_SUBMITTED",
                        "",
                        "",
                        "",
                        "",
                        "",
                        "",
                        ""
                ));
                continue;
            }

            Submission latest = studentSubs.get(0);
            Instant dueSnapshot = latest.getDueAtSnapshot() != null
                    ? latest.getDueAtSnapshot()
                    : assignment.getDueAt();
            boolean isLate = latest.getSubmittedAt() != null
                    && dueSnapshot != null
                    && latest.getSubmittedAt().isAfter(dueSnapshot);

            Grade latestGrade = gradesBySubmissionId.get(latest.getSubmissionId());
            String scoreStr = (latestGrade != null && latestGrade.getScore() != null)
                    ? formatScore(latestGrade.getScore())
                    : "";
            String gradeStatusStr = (latestGrade != null && latestGrade.getStatus() != null)
                    ? latestGrade.getStatus().name()
                    : "UNGRADED";
            String feedbackStr = (latestGrade != null && latestGrade.getFeedback() != null)
                    ? sanitizeCsvCell(latestGrade.getFeedback())
                    : "";

            String latestPublishedScoreStr = "";
            for (Submission attempt : studentSubs) {
                Grade g = gradesBySubmissionId.get(attempt.getSubmissionId());
                if (g != null && g.getStatus() == GradeStatus.PUBLISHED && g.getScore() != null) {
                    latestPublishedScoreStr = formatScore(g.getScore());
                    break;
                }
            }

            rows.add(new CsvGradeRow(
                    safeStudentCode,
                    safeFullName,
                    memberStatus,
                    "SUBMITTED",
                    latest.getAttemptNo() != null ? String.valueOf(latest.getAttemptNo()) : "",
                    latest.getSubmittedAt() != null ? latest.getSubmittedAt().toString() : "",
                    String.valueOf(isLate),
                    scoreStr,
                    gradeStatusStr,
                    latestPublishedScoreStr,
                    feedbackStr
            ));
        }
        return rows;
    }

    private void streamSubmissionsZip(Assignment assignment, HttpServletResponse response) throws IOException {
        List<PlannedZipEntry> entries = collectPlannedZipEntries(assignment);

        String filename = "submissions_assignment_" + assignment.getAssignmentId() + ".zip";
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType("application/zip");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, HttpDownloadHelper.buildContentDisposition(filename));
        response.setHeader(NOSNIFF_HEADER, NOSNIFF_VALUE);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        // Tuyet doi KHONG set Content-Length de Tomcat stream theo Transfer-Encoding: chunked (TC16)
        response.flushBuffer();

        byte[] buffer = new byte[StorageService.STREAM_BUFFER_SIZE];
        try (ZipOutputStream zipOut = createZipOutputStream(response.getOutputStream())) {
            for (PlannedZipEntry planned : entries) {
                ZipEntry zipEntry = new ZipEntry(planned.entryPath());
                if (planned.createdAt() != null) {
                    zipEntry.setTime(planned.createdAt().toEpochMilli());
                }
                zipOut.putNextEntry(zipEntry);
                try (InputStream fileIn = Files.newInputStream(planned.diskPath(), StandardOpenOption.READ)) {
                    int bytesRead;
                    while ((bytesRead = fileIn.read(buffer)) != -1) {
                        if (bytesRead > 0) {
                            zipOut.write(buffer, 0, bytesRead);
                        }
                    }
                }
                zipOut.closeEntry();
                zipOut.flush();
            }
            zipOut.finish();
            zipOut.flush();
        }
        response.flushBuffer();
    }

    private List<PlannedZipEntry> collectPlannedZipEntries(Assignment assignment) {
        List<Submission> allSubmissions =
                submissionRepository.findByAssignmentIdOrderByStudentIdAscAttemptNoDesc(assignment.getAssignmentId());
        if (allSubmissions.isEmpty()) {
            return Collections.emptyList();
        }

        Map<Long, Submission> latestByStudent = new HashMap<>();
        for (Submission sub : allSubmissions) {
            if (sub == null || sub.getStudentId() == null || sub.getSubmissionId() == null) {
                continue;
            }
            Submission current = latestByStudent.get(sub.getStudentId());
            if (current == null || compareAttemptNo(sub.getAttemptNo(), current.getAttemptNo()) > 0) {
                latestByStudent.put(sub.getStudentId(), sub);
            }
        }
        if (latestByStudent.isEmpty()) {
            return Collections.emptyList();
        }

        Map<Long, User> usersById = new HashMap<>();
        for (User user : userLookup.findAllById(new ArrayList<>(latestByStudent.keySet()))) {
            if (user != null && user.getUserId() != null) {
                usersById.put(user.getUserId(), user);
            }
        }

        List<Long> latestSubmissionIds = latestByStudent.values().stream()
                .map(Submission::getSubmissionId)
                .toList();
        Map<Long, List<SubmissionFile>> filesBySubmissionId = new HashMap<>();
        for (SubmissionFile sf : submissionFileRepository.findBySubmissionIdIn(latestSubmissionIds)) {
            if (sf != null && sf.getSubmissionId() != null) {
                filesBySubmissionId.computeIfAbsent(sf.getSubmissionId(), k -> new ArrayList<>()).add(sf);
            }
        }
        for (List<SubmissionFile> fileList : filesBySubmissionId.values()) {
            fileList.sort(Comparator
                    .comparing(SubmissionFile::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(SubmissionFile::getSubmissionFileId, Comparator.nullsLast(Comparator.naturalOrder())));
        }

        List<StudentLatestSubmission> orderedStudents = new ArrayList<>(latestByStudent.size());
        for (Map.Entry<Long, Submission> entry : latestByStudent.entrySet()) {
            Long studentId = entry.getKey();
            User user = usersById.get(studentId);
            String studentCode = (user != null && user.getStudentCode() != null) ? user.getStudentCode() : "";
            String fullName = (user != null && user.getFullName() != null) ? user.getFullName() : "";
            orderedStudents.add(new StudentLatestSubmission(studentId, studentCode, fullName, entry.getValue()));
        }
        orderedStudents.sort(Comparator
                .comparing(StudentLatestSubmission::studentCode)
                .thenComparing(StudentLatestSubmission::studentId));

        Set<String> usedFolderNames = new HashSet<>();
        List<PlannedZipEntry> plannedEntries = new ArrayList<>();

        for (StudentLatestSubmission item : orderedStudents) {
            List<SubmissionFile> files = filesBySubmissionId.get(item.submission().getSubmissionId());
            if (files == null || files.isEmpty()) {
                continue;
            }

            String baseFolder = buildStudentFolderName(item.studentCode(), item.fullName(), item.studentId());
            String folderName = deduplicateFolderName(baseFolder, usedFolderNames);
            Set<String> usedFilenamesInFolder = new HashSet<>();

            for (SubmissionFile sf : files) {
                Path diskPath;
                try {
                    diskPath = storageService.resolveStoragePath(sf.getStorageKey());
                } catch (SecurityException ex) {
                    throw new ApiException(
                            HttpStatus.INTERNAL_SERVER_ERROR,
                            "INVALID_STORAGE_KEY",
                            "Khóa lưu trữ tệp bài nộp không hợp lệ."
                    );
                }
                if (!Files.isRegularFile(diskPath)) {
                    throw new ApiException(
                            HttpStatus.INTERNAL_SERVER_ERROR,
                            "STORAGE_FILE_MISSING",
                            "Không tìm thấy tệp bài nộp trên đĩa lưu trữ máy chủ."
                    );
                }

                String sanitizedFile = sanitizeZipEntryFilename(sf.getOriginalName());
                String uniqueFile = deduplicateFilename(sanitizedFile, usedFilenamesInFolder);
                String entryPath = folderName + "/" + uniqueFile;
                plannedEntries.add(new PlannedZipEntry(entryPath, diskPath, sf.getCreatedAt()));
            }
        }
        return plannedEntries;
    }

    private Assignment requireTeacherOwnedAssignment(
            Long assignmentId,
            User currentUser,
            HttpServletRequest request
    ) {
        if (currentUser.getRole() != UserRole.TEACHER) {
            auditService.logAccessDenied(
                    currentUser.getUserId(),
                    TARGET_ASSIGNMENT,
                    assignmentId,
                    request,
                    "Vai trò " + currentUser.getRole() + " không được phép xuất dữ liệu bài tập."
            );
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "FORBIDDEN",
                    "Chỉ giảng viên phụ trách lớp học mới có quyền xuất dữ liệu bài tập."
            );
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

        if (!Objects.equals(classroom.getTeacherId(), currentUser.getUserId())) {
            auditService.logAccessDenied(
                    currentUser.getUserId(),
                    TARGET_ASSIGNMENT,
                    assignmentId,
                    request,
                    "Giảng viên userId=" + currentUser.getUserId()
                            + " không sở hữu lớp classId=" + classroom.getClassId()
            );
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "FORBIDDEN",
                    "Bạn không có quyền xuất dữ liệu bài tập thuộc lớp học của giảng viên khác."
            );
        }

        return assignment;
    }

    private static String deduplicateFolderName(String baseFolder, Set<String> usedLowerFolders) {
        if (usedLowerFolders.add(baseFolder.toLowerCase(Locale.ROOT))) {
            return baseFolder;
        }
        int counter = 2;
        while (true) {
            String candidate = baseFolder + "(" + counter + ")";
            if (usedLowerFolders.add(candidate.toLowerCase(Locale.ROOT))) {
                return candidate;
            }
            counter++;
        }
    }

    private static int compareAttemptNo(Integer a, Integer b) {
        int left = (a != null) ? a : 0;
        int right = (b != null) ? b : 0;
        return Integer.compare(left, right);
    }

    private static String formatScore(BigDecimal score) {
        return score.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static boolean isFormulaTrigger(char ch) {
        return ch == '=' || ch == '+' || ch == '-' || ch == '@' || ch == '\t' || ch == '\r';
    }

    private static String trimUnderscores(String input) {
        int start = 0;
        int end = input.length();
        while (start < end && input.charAt(start) == '_') {
            start++;
        }
        while (end > start && input.charAt(end - 1) == '_') {
            end--;
        }
        return input.substring(start, end);
    }

    @FunctionalInterface
    private interface UserRepositoryAdapter {
        List<User> findAllById(List<Long> ids);
    }

    private record MemberContext(
            Long studentId,
            ClassMember member,
            String rawStudentCode,
            String rawFullName
    ) {
    }

    private record StudentLatestSubmission(
            Long studentId,
            String studentCode,
            String fullName,
            Submission submission
    ) {
    }

    private record PlannedZipEntry(
            String entryPath,
            Path diskPath,
            Instant createdAt
    ) {
    }

    private record CsvGradeRow(
            String studentCode,
            String fullName,
            String memberStatus,
            String submissionStatus,
            String attemptNo,
            String submittedAt,
            String isLate,
            String score,
            String gradeStatus,
            String latestPublishedScore,
            String feedback
    ) {
    }
}
