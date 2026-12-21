package com.lan.assignment.common.storage;

import com.lan.assignment.common.config.AppProperties;
import com.lan.assignment.common.error.ApiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Quan ly kho tep cuc bo da nen tang (Windows & macOS) bang java.nio.file.Path.
 * Thu muc tmp va storage phai nam cung phan vung o dia de ATOMIC_MOVE dat O(1).
 * Ho tro stream mot luot (single-pass 64 KiB) tinh SHA-256 khong giu ket noi CSDL.
 */
@Service
public class StorageService {

    public static final int STREAM_BUFFER_SIZE = 64 * 1024; // 64 KiB (65536 bytes)
    public static final int MAX_FILENAME_LENGTH = 255;
    private static final long DEFAULT_MAX_TOTAL_BYTES = 52_428_800L; // 50 MiB
    private static final int DEFAULT_MAX_FILES = 5;

    private final Path baseDir;
    private final Path tmpDir;
    private final Path storageDir;
    private final long minFreeBytes;
    private final int defaultMaxFilesPerSubmission;
    private final long defaultMaxTotalBytesPerSubmission;
    private final TikaFileValidator tikaFileValidator;

    public StorageService(AppProperties props) throws IOException {
        this(props, new TikaFileValidator(props));
    }

    @Autowired
    public StorageService(AppProperties props, TikaFileValidator tikaFileValidator) throws IOException {
        this.baseDir = Path.of(props.storage().baseDir()).toAbsolutePath().normalize();
        this.tmpDir = this.baseDir.resolve("tmp");
        this.storageDir = this.baseDir.resolve("storage");
        this.minFreeBytes = props.storage().minFreeBytes();
        this.defaultMaxFilesPerSubmission = props.storage().maxFilesPerSubmission() > 0
                ? props.storage().maxFilesPerSubmission()
                : DEFAULT_MAX_FILES;
        this.defaultMaxTotalBytesPerSubmission = props.storage().maxTotalBytesPerSubmission() > 0
                ? props.storage().maxTotalBytesPerSubmission()
                : DEFAULT_MAX_TOTAL_BYTES;
        this.tikaFileValidator = (tikaFileValidator != null) ? tikaFileValidator : new TikaFileValidator(props);
        Files.createDirectories(this.tmpDir);
        Files.createDirectories(this.storageDir);
    }

    public Path getTmpDir() {
        return tmpDir;
    }

    public Path getStorageDir() {
        return storageDir;
    }

    public long getUsableSpaceBytes() throws IOException {
        return Files.getFileStore(storageDir).getUsableSpace();
    }

    public boolean hasSufficientDiskSpace() throws IOException {
        return getUsableSpaceBytes() >= minFreeBytes;
    }

    public void ensureSufficientDiskSpace() {
        boolean sufficient;
        try {
            sufficient = hasSufficientDiskSpace();
        } catch (IOException e) {
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "STORAGE_IO_ERROR",
                    "Không thể kiểm tra dung lượng trống ổ đĩa máy chủ."
            );
        }
        if (!sufficient) {
            throw new ApiException(
                    HttpStatus.INSUFFICIENT_STORAGE,
                    "INSUFFICIENT_STORAGE",
                    "Ổ đĩa máy chủ không đủ dung lượng trống an toàn (tối thiểu 5 GB)."
            );
        }
    }

    public String generateStorageKey() {
        LocalDate today = LocalDate.now();
        return String.format("%04d/%02d/%s", today.getYear(), today.getMonthValue(), UUID.randomUUID());
    }

    public Path resolveStoragePath(String storageKey) {
        if (storageKey == null || storageKey.isBlank() || storageKey.contains("\\") || storageKey.contains("\0")) {
            throw new SecurityException("Invalid storage key (path traversal blocked)");
        }
        Path resolved = storageDir.resolve(storageKey).normalize();
        if (!resolved.startsWith(storageDir) || resolved.equals(storageDir)) {
            throw new SecurityException("Invalid storage key (path traversal blocked)");
        }
        return resolved;
    }

    public Path moveAtomicallyFromTmp(Path tempFile, String storageKey) throws IOException {
        Path target = resolveStoragePath(storageKey);
        Files.createDirectories(target.getParent());
        return Files.move(tempFile, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Lam sach ten tep goc: cat bo moi duong dan thu muc (/ hoac \), ky tu dieu khien,
     * chuan hoa UTF-8 NFC giu nguyen tieng Viet co dau va gioi han toi da 255 ky tu.
     */
    public String sanitizeOriginalFilename(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILENAME", "Tên tệp tải lên không hợp lệ.");
        }
        String normalized = Normalizer.normalize(rawName, Normalizer.Form.NFC);
        int lastSeparator = Math.max(normalized.lastIndexOf('/'), normalized.lastIndexOf('\\'));
        String baseName = (lastSeparator >= 0) ? normalized.substring(lastSeparator + 1) : normalized;

        StringBuilder sb = new StringBuilder(baseName.length());
        for (int i = 0; i < baseName.length(); i++) {
            char ch = baseName.charAt(i);
            if (Character.isISOControl(ch) || ch == '/' || ch == '\\') {
                continue;
            }
            sb.append(ch);
        }

        String cleaned = sb.toString().trim();
        if (cleaned.isEmpty() || ".".equals(cleaned) || "..".equals(cleaned)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILENAME", "Tên tệp tải lên không hợp lệ.");
        }

        if (cleaned.length() <= MAX_FILENAME_LENGTH) {
            return cleaned;
        }

        int dot = cleaned.lastIndexOf('.');
        if (dot > 0 && (cleaned.length() - dot) <= 21) {
            String extWithDot = cleaned.substring(dot);
            int maxStemLen = MAX_FILENAME_LENGTH - extWithDot.length();
            return truncateSafeUtf16(cleaned.substring(0, dot), maxStemLen) + extWithDot;
        }
        return truncateSafeUtf16(cleaned, MAX_FILENAME_LENGTH);
    }

    public String extractExtension(String filename) {
        if (filename == null || filename.isBlank()) {
            return "";
        }
        int dot = filename.lastIndexOf('.');
        if (dot <= 0 || dot == filename.length() - 1) {
            return "";
        }
        return filename.substring(dot + 1).trim().toLowerCase(Locale.ROOT);
    }

    public StagedFile stageStream(InputStream inputStream, String rawOriginalName) {
        return stageStream(inputStream, rawOriginalName, defaultMaxTotalBytesPerSubmission);
    }

    /**
     * Stream mot luot (single-pass) tu InputStream vao data/tmp voi bo dem 64 KiB + DigestOutputStream(SHA-256).
     * Neu vuot qua maxBytes giua chung hoac tep rong 0 byte, lap tuc huy va xoa tep tam.
     */
    public StagedFile stageStream(InputStream inputStream, String rawOriginalName, long maxBytes) {
        ensureSufficientDiskSpace();
        if (inputStream == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_FILE", "Luồng dữ liệu tệp tải lên không hợp lệ.");
        }
        String sanitizedName = sanitizeOriginalFilename(rawOriginalName);
        String extension = extractExtension(sanitizedName);
        long effectiveMaxBytes = (maxBytes > 0) ? maxBytes : defaultMaxTotalBytesPerSubmission;
        return stageSingleStreamUncheckedSpace(inputStream, sanitizedName, extension, effectiveMaxBytes);
    }

    public StagedFile stageAndValidateStream(
            InputStream inputStream,
            String rawOriginalName,
            long maxBytes,
            Collection<String> allowedExtensions
    ) {
        StagedFile staged = stageStream(inputStream, rawOriginalName, maxBytes);
        boolean valid = false;
        try {
            StagedFile validated = tikaFileValidator.validate(staged, allowedExtensions);
            valid = true;
            return validated;
        } finally {
            if (!valid) {
                deleteQuietly(staged.tempPath());
            }
        }
    }

    public List<StagedFile> stageMultipartFiles(List<MultipartFile> files) {
        return stageMultipartFiles(files, defaultMaxFilesPerSubmission, defaultMaxTotalBytesPerSubmission);
    }

    public List<StagedFile> stageMultipartFiles(List<MultipartFile> files, int maxFiles, long maxTotalBytes) {
        if (files == null || files.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_SUBMISSION", "Vui lòng chọn ít nhất một tệp để nộp.");
        }
        int effectiveMaxFiles = (maxFiles > 0) ? maxFiles : defaultMaxFilesPerSubmission;
        if (files.size() > effectiveMaxFiles) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "TOO_MANY_FILES",
                    "Số lượng tệp vượt quá giới hạn cho phép (tối đa " + effectiveMaxFiles + " tệp)."
            );
        }
        ensureSufficientDiskSpace();

        long effectiveMaxTotalBytes = (maxTotalBytes > 0) ? maxTotalBytes : defaultMaxTotalBytesPerSubmission;
        long remainingBytes = effectiveMaxTotalBytes;
        List<StagedFile> stagedFiles = new ArrayList<>(files.size());
        boolean allSucceeded = false;

        try {
            for (MultipartFile file : files) {
                if (file == null) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_FILE", "Tệp tải lên không hợp lệ.");
                }
                String sanitizedName = sanitizeOriginalFilename(file.getOriginalFilename());
                String extension = extractExtension(sanitizedName);
                if (remainingBytes <= 0L) {
                    throw new ApiException(
                            HttpStatus.CONTENT_TOO_LARGE,
                            "PAYLOAD_TOO_LARGE",
                            "Tổng dung lượng các tệp vượt quá giới hạn cho phép (" + effectiveMaxTotalBytes + " byte)."
                    );
                }
                try (InputStream in = file.getInputStream()) {
                    StagedFile staged = stageSingleStreamUncheckedSpace(in, sanitizedName, extension, remainingBytes);
                    stagedFiles.add(staged);
                    remainingBytes -= staged.sizeBytes();
                } catch (IOException e) {
                    throw new ApiException(
                            HttpStatus.INTERNAL_SERVER_ERROR,
                            "STORAGE_IO_ERROR",
                            "Lỗi đọc luồng tệp tải lên: " + sanitizedName
                    );
                }
            }
            allSucceeded = true;
            return Collections.unmodifiableList(stagedFiles);
        } finally {
            if (!allSucceeded) {
                deleteAllQuietly(stagedFiles);
            }
        }
    }

    public List<StagedFile> stageAndValidateMultipartFiles(
            List<MultipartFile> files,
            Collection<String> allowedExtensions
    ) {
        return stageAndValidateMultipartFiles(
                files,
                defaultMaxFilesPerSubmission,
                defaultMaxTotalBytesPerSubmission,
                allowedExtensions
        );
    }

    public List<StagedFile> stageAndValidateMultipartFiles(
            List<MultipartFile> files,
            int maxFiles,
            long maxTotalBytes,
            Collection<String> allowedExtensions
    ) {
        List<StagedFile> staged = stageMultipartFiles(files, maxFiles, maxTotalBytes);
        List<StagedFile> validated = new ArrayList<>(staged.size());
        boolean allValid = false;
        try {
            for (StagedFile sf : staged) {
                validated.add(tikaFileValidator.validate(sf, allowedExtensions));
            }
            allValid = true;
            return Collections.unmodifiableList(validated);
        } finally {
            if (!allValid) {
                deleteAllQuietly(staged);
            }
        }
    }

    public boolean deleteQuietly(Path path) {
        if (path == null) {
            return false;
        }
        try {
            return Files.deleteIfExists(path);
        } catch (IOException ignored) {
            return false;
        }
    }

    public void deleteAllQuietly(Collection<StagedFile> stagedFiles) {
        if (stagedFiles == null) {
            return;
        }
        for (StagedFile sf : stagedFiles) {
            if (sf != null) {
                deleteQuietly(sf.tempPath());
            }
        }
    }

    /**
     * Xoa an toan cac tep tam trong data/tmp co thoi gian chinh sua cu hon maxAge (vi du > 2 gio).
     */
    public int cleanupStaleTempFiles(Duration maxAge) {
        if (maxAge == null || maxAge.isNegative()) {
            throw new IllegalArgumentException("maxAge must be non-null and non-negative");
        }
        if (!Files.isDirectory(tmpDir)) {
            return 0;
        }
        Instant cutoff = Instant.now().minus(maxAge);
        int deletedCount = 0;
        try (Stream<Path> entries = Files.list(tmpDir)) {
            List<Path> candidates = entries.toList();
            for (Path entry : candidates) {
                Path normalized = entry.normalize();
                if (!normalized.startsWith(tmpDir) || normalized.equals(tmpDir)) {
                    continue;
                }
                try {
                    if (!Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS)) {
                        continue;
                    }
                    Instant lastModified = Files.getLastModifiedTime(normalized, LinkOption.NOFOLLOW_LINKS).toInstant();
                    if (lastModified.isBefore(cutoff) && Files.deleteIfExists(normalized)) {
                        deletedCount++;
                    }
                } catch (IOException ignored) {
                    // Bo qua tep dang duoc xu ly hoac vua bi luong khac xoa
                }
            }
        } catch (IOException ignored) {
            return deletedCount;
        }
        return deletedCount;
    }

    private StagedFile stageSingleStreamUncheckedSpace(
            InputStream inputStream,
            String sanitizedName,
            String extension,
            long maxAllowedBytes
    ) {
        Path tempFile;
        try {
            Files.createDirectories(tmpDir);
            tempFile = Files.createTempFile(tmpDir, "upload-", ".part");
        } catch (IOException e) {
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "STORAGE_IO_ERROR",
                    "Không thể khởi tạo tệp tạm trên máy chủ."
            );
        }

        MessageDigest sha256;
        try {
            sha256 = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            deleteQuietly(tempFile);
            throw new IllegalStateException("SHA-256 MessageDigest unavailable", e);
        }

        long totalBytes = 0L;
        boolean succeeded = false;
        try {
            try (OutputStream fileOut = Files.newOutputStream(
                    tempFile,
                    StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING
            );
                 DigestOutputStream digestOut = new DigestOutputStream(fileOut, sha256)) {

                byte[] buffer = new byte[STREAM_BUFFER_SIZE];
                int bytesRead;
                while ((bytesRead = inputStream.read(buffer)) != -1) {
                    if (bytesRead == 0) {
                        continue;
                    }
                    totalBytes += bytesRead;
                    if (totalBytes > maxAllowedBytes) {
                        throw new ApiException(
                                HttpStatus.CONTENT_TOO_LARGE,
                                "PAYLOAD_TOO_LARGE",
                                "Tổng dung lượng tệp vượt quá giới hạn cho phép."
                        );
                    }
                    digestOut.write(buffer, 0, bytesRead);
                }
                digestOut.flush();
            } catch (IOException e) {
                throw new ApiException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "STORAGE_IO_ERROR",
                        "Lỗi ghi luồng dữ liệu tệp tạm: " + sanitizedName
                );
            }

            if (totalBytes == 0L) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "EMPTY_FILE",
                        "Tệp tải lên không được rỗng (0 byte): " + sanitizedName
                );
            }

            String sha256Hex = HexFormat.of().formatHex(sha256.digest());
            succeeded = true;
            return new StagedFile(
                    tempFile,
                    sanitizedName,
                    extension,
                    totalBytes,
                    sha256Hex,
                    "application/octet-stream"
            );
        } finally {
            if (!succeeded) {
                deleteQuietly(tempFile);
            }
        }
    }

    private static String truncateSafeUtf16(String input, int maxChars) {
        if (maxChars <= 0) {
            return "";
        }
        if (input.length() <= maxChars) {
            return input;
        }
        int end = maxChars;
        if (Character.isHighSurrogate(input.charAt(end - 1))) {
            end--;
        }
        return input.substring(0, end);
    }
}
