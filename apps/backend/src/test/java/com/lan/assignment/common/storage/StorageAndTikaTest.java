package com.lan.assignment.common.storage;

import com.lan.assignment.common.config.AppProperties;
import com.lan.assignment.common.error.ApiException;
import com.lan.assignment.common.error.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StorageAndTikaTest {

    private static final List<String> DEFAULT_EXTENSIONS = List.of(
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
            "txt", "md", "csv", "zip", "java", "py", "c", "cpp", "sql", "png", "jpg"
    );

    @TempDir
    Path tempBaseDir;

    private TikaFileValidator tikaValidator;
    private StorageService storageService;

    @BeforeEach
    void setUp() throws IOException {
        AppProperties props = buildProps(tempBaseDir, 1024L, 5, 52_428_800L);
        this.tikaValidator = new TikaFileValidator(props);
        this.storageService = new StorageService(props, tikaValidator);
    }

    @Test
    void singlePass64KiBStreamingComputesExactSha256AndMovesAtomically() throws Exception {
        // Tao payload ~200 KiB (> 3 lan bo dem 64 KiB) de kiem chung multi-chunk single-pass
        byte[] payload = new byte[200 * 1024 + 357];
        byte[] pdfHeader = "%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\nendobj\n".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(pdfHeader, 0, payload, 0, pdfHeader.length);
        for (int i = pdfHeader.length; i < payload.length; i++) {
            payload[i] = (byte) ((i * 31 + 7) & 0x7F);
        }

        String expectedSha256 = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(payload)
        );

        StagedFile staged = storageService.stageStream(
                new ByteArrayInputStream(payload),
                "C:\\Users\\SinhVien\\../../Báo cáo\u0000 Bài tập 1.pdf",
                1024 * 1024L
        );

        assertEquals("Báo cáo Bài tập 1.pdf", staged.originalName());
        assertEquals("pdf", staged.extension());
        assertEquals(payload.length, staged.sizeBytes());
        assertEquals(expectedSha256, staged.sha256());
        assertTrue(Files.exists(staged.tempPath()));

        StagedFile validated = tikaValidator.validate(staged);
        assertEquals("application/pdf", validated.detectedMimeType());

        String storageKey = storageService.generateStorageKey();
        Path finalPath = storageService.moveAtomicallyFromTmp(validated.tempPath(), storageKey);

        assertFalse(Files.exists(validated.tempPath()), "Temp file must no longer exist after ATOMIC_MOVE");
        assertTrue(Files.exists(finalPath), "Moved file must exist in storage/");
        assertTrue(finalPath.startsWith(storageService.getStorageDir()));
        assertArrayEquals(payload, Files.readAllBytes(finalPath));
    }

    @Test
    void pathTraversalInResolveStoragePathIsBlocked() {
        assertThrows(SecurityException.class, () -> storageService.resolveStoragePath("../../etc/passwd"));
        assertThrows(SecurityException.class, () -> storageService.resolveStoragePath("..\\..\\Windows\\System32\\cmd.exe"));
        assertThrows(SecurityException.class, () -> storageService.resolveStoragePath("2026/12/../../../secret.txt"));
        assertThrows(SecurityException.class, () -> storageService.resolveStoragePath(""));
    }

    @Test
    void oversizedStreamAbortsMidStreamAndLeavesZeroTempFilesBehind() throws IOException {
        byte[] oversized = new byte[150 * 1024]; // 150 KiB > 100 KiB limit
        for (int i = 0; i < oversized.length; i++) {
            oversized[i] = 'A';
        }

        ApiException ex = assertThrows(ApiException.class, () ->
                storageService.stageStream(new ByteArrayInputStream(oversized), "large.txt", 100 * 1024L)
        );
        assertEquals(HttpStatus.CONTENT_TOO_LARGE, ex.getStatus());
        assertEquals("PAYLOAD_TOO_LARGE", ex.getCode());
        assertEquals(0L, countFilesInDir(storageService.getTmpDir()), "Zero temp files must remain after abort");

        // Kiem tra multi-file: tep thu 2 vuot tong dung luong -> phai xoa ca tep tam thu 1 va thu 2
        MockMultipartFile file1 = new MockMultipartFile("files", "part1.txt", "text/plain", new byte[60 * 1024]);
        MockMultipartFile file2 = new MockMultipartFile("files", "part2.txt", "text/plain", new byte[60 * 1024]);

        ApiException multiEx = assertThrows(ApiException.class, () ->
                storageService.stageMultipartFiles(List.of(file1, file2), 5, 100 * 1024L)
        );
        assertEquals(HttpStatus.CONTENT_TOO_LARGE, multiEx.getStatus());
        assertEquals("PAYLOAD_TOO_LARGE", multiEx.getCode());
        assertEquals(0L, countFilesInDir(storageService.getTmpDir()), "All staged temp files must be cleaned up");
    }

    @Test
    void emptyZeroByteStreamIsRejectedAndLeavesZeroTempFiles() throws IOException {
        ApiException ex = assertThrows(ApiException.class, () ->
                storageService.stageStream(new ByteArrayInputStream(new byte[0]), "empty.txt", 1024L)
        );
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        assertEquals("EMPTY_FILE", ex.getCode());
        assertEquals(0L, countFilesInDir(storageService.getTmpDir()));
    }

    @Test
    void insufficientDiskSpaceThrows507() throws IOException {
        AppProperties lowDiskProps = buildProps(tempBaseDir.resolve("lowdisk"), Long.MAX_VALUE, 5, 52_428_800L);
        StorageService lowDiskStorage = new StorageService(lowDiskProps);

        ApiException ex = assertThrows(ApiException.class, () ->
                lowDiskStorage.stageStream(new ByteArrayInputStream("abc".getBytes(StandardCharsets.UTF_8)), "a.txt", 1024L)
        );
        assertEquals(HttpStatus.INSUFFICIENT_STORAGE, ex.getStatus());
        assertEquals("INSUFFICIENT_STORAGE", ex.getCode());
    }

    @Test
    void tc07SpoofedExeAndBinariesRenamedToAllowedExtensionsAreRejectedWith415() throws IOException {
        // 1. Windows PE .exe (MZ...) doi ten thanh baitap.pdf (TC07)
        byte[] windowsPeExe = new byte[]{
                'M', 'Z', (byte) 0x90, 0x00, 0x03, 0x00, 0x00, 0x00,
                0x04, 0x00, 0x00, 0x00, (byte) 0xFF, (byte) 0xFF, 0x00, 0x00
        };
        ApiException exeAsPdf = assertThrows(ApiException.class, () ->
                storageService.stageAndValidateStream(
                        new ByteArrayInputStream(windowsPeExe),
                        "baitap.pdf",
                        1024 * 1024L,
                        null
                )
        );
        assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE, exeAsPdf.getStatus());
        assertEquals("UNSUPPORTED_MEDIA_TYPE", exeAsPdf.getCode());
        assertEquals(0L, countFilesInDir(storageService.getTmpDir()));

        // 2. ELF binary doi ten thanh baitap.pdf
        byte[] elfBinary = new byte[]{
                0x7F, 'E', 'L', 'F', 0x02, 0x01, 0x01, 0x00,
                0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x02, 0x00
        };
        ApiException elfAsPdf = assertThrows(ApiException.class, () ->
                storageService.stageAndValidateStream(
                        new ByteArrayInputStream(elfBinary),
                        "baitap.pdf",
                        1024 * 1024L,
                        null
                )
        );
        assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE, elfAsPdf.getStatus());

        // 3. Mach-O binary doi ten thanh baitap.pdf
        byte[] machOBinary = new byte[]{
                (byte) 0xCF, (byte) 0xFA, (byte) 0xED, (byte) 0xFE, 0x07, 0x00, 0x00, 0x01
        };
        ApiException machOAsPdf = assertThrows(ApiException.class, () ->
                storageService.stageAndValidateStream(
                        new ByteArrayInputStream(machOBinary),
                        "baitap.pdf",
                        1024 * 1024L,
                        null
                )
        );
        assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE, machOAsPdf.getStatus());

        // 4. Random non-PDF bytes doi ten thanh baitap.pdf / photo.png / archive.zip
        byte[] randomNonPdf = new byte[]{0x01, 0x02, 0x03, 0x04, 0x10, 0x20, 0x30, 0x40};
        for (String spoofedName : List.of("spoof.pdf", "spoof.png", "spoof.jpg", "spoof.zip", "spoof.docx")) {
            ApiException spoofEx = assertThrows(ApiException.class, () ->
                    storageService.stageAndValidateStream(
                            new ByteArrayInputStream(randomNonPdf),
                            spoofedName,
                            1024 * 1024L,
                            null
                    )
            );
            assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE, spoofEx.getStatus());
        }

        // 5. Shell script nguy hiem doi ten thanh notes.txt
        byte[] shellScript = "#!/bin/bash\nrm -rf /tmp/test\n".getBytes(StandardCharsets.UTF_8);
        ApiException shEx = assertThrows(ApiException.class, () ->
                storageService.stageAndValidateStream(
                        new ByteArrayInputStream(shellScript),
                        "notes.txt",
                        1024 * 1024L,
                        null
                )
        );
        assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE, shEx.getStatus());
    }

    @Test
    void validPdfValidDocxAndValidJavaSourceFilesPassValidation() throws IOException {
        // 1. Valid PDF
        byte[] validPdf = "%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF\n"
                .getBytes(StandardCharsets.US_ASCII);
        StagedFile pdfStaged = storageService.stageAndValidateStream(
                new ByteArrayInputStream(validPdf),
                "BaiTapLon.pdf",
                1024 * 1024L,
                null
        );
        assertEquals("application/pdf", pdfStaged.detectedMimeType());
        storageService.deleteQuietly(pdfStaged.tempPath());

        // 2. Valid DOCX (ZIP container PK\x03\x04 + [Content_Types].xml + filename .docx)
        byte[] validDocx = buildMinimalOoxmlZipBytes();
        StagedFile docxStaged = storageService.stageAndValidateStream(
                new ByteArrayInputStream(validDocx),
                "BaoCaoNhom1.docx",
                1024 * 1024L,
                null
        );
        assertEquals(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                docxStaged.detectedMimeType()
        );
        storageService.deleteQuietly(docxStaged.tempPath());

        // 3. Valid .java source file
        byte[] validJava = """
                package com.lan.demo;

                public class Solution {
                    public static void main(String[] args) {
                        System.out.println("Xin chào hệ thống nộp bài mạng LAN!");
                    }
                }
                """.getBytes(StandardCharsets.UTF_8);
        StagedFile javaStaged = storageService.stageAndValidateStream(
                new ByteArrayInputStream(validJava),
                "Solution.java",
                1024 * 1024L,
                null
        );
        assertTrue(javaStaged.detectedMimeType().startsWith("text/"));
        storageService.deleteQuietly(javaStaged.tempPath());
    }

    @Test
    void staleTempFilesOlderThanTwoHoursAreDeletedWhileFreshTempFilesArePreserved() throws IOException {
        Path staleFile = Files.createTempFile(storageService.getTmpDir(), "upload-stale-", ".part");
        Files.writeString(staleFile, "stale-content", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(
                staleFile,
                FileTime.from(Instant.now().minus(Duration.ofHours(2).plusMinutes(10)))
        );

        Path freshFile = Files.createTempFile(storageService.getTmpDir(), "upload-fresh-", ".part");
        Files.writeString(freshFile, "fresh-content", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(
                freshFile,
                FileTime.from(Instant.now().minus(Duration.ofMinutes(30)))
        );

        TmpCleanupScheduler scheduler = new TmpCleanupScheduler(storageService);
        int deleted = scheduler.cleanupNow();

        assertEquals(1, deleted);
        assertFalse(Files.exists(staleFile), "Stale temp file (> 2h) must be deleted");
        assertTrue(Files.exists(freshFile), "Fresh temp file (< 2h) must be preserved");
    }

    @Test
    void globalExceptionHandlerProducesCompleteRfc7807ProblemDetails() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();

        ProblemDetail forbidden = handler.handleAccessDenied(new AccessDeniedException("denied"));
        assertEquals(403, forbidden.getStatus());
        assertEquals("FORBIDDEN", forbidden.getProperties().get("code"));
        assertNotNull(forbidden.getProperties().get("timestamp"));

        ProblemDetail unauthorized = handler.handleAuthentication(new BadCredentialsException("bad creds"));
        assertEquals(401, unauthorized.getStatus());
        assertEquals("UNAUTHORIZED", unauthorized.getProperties().get("code"));

        ProblemDetail missingParam = handler.handleMissingParameter(
                new MissingServletRequestParameterException("assignmentId", "Long")
        );
        assertEquals(400, missingParam.getStatus());
        assertEquals("MISSING_PARAMETER", missingParam.getProperties().get("code"));

        ProblemDetail badMultipart = handler.handleMultipartException(new MultipartException("corrupt boundary"));
        assertEquals(400, badMultipart.getStatus());
        assertEquals("INVALID_MULTIPART", badMultipart.getProperties().get("code"));

        ProblemDetail tooLargeViaMultipart = handler.handleMultipartException(
                new MaxUploadSizeExceededException(52_428_800L)
        );
        assertEquals(413, tooLargeViaMultipart.getStatus());
        assertEquals("PAYLOAD_TOO_LARGE", tooLargeViaMultipart.getProperties().get("code"));

        ProblemDetail illegalArg = handler.handleIllegalArgument(new IllegalArgumentException("Tham số sai"));
        assertEquals(400, illegalArg.getStatus());
        assertEquals("BAD_REQUEST", illegalArg.getProperties().get("code"));

        ResponseEntity<ProblemDetail> standardNotFound = handler.handleErrorResponseException(
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy")
        );
        assertEquals(404, standardNotFound.getStatusCode().value());
        assertNotNull(standardNotFound.getBody());
        assertNotNull(standardNotFound.getBody().getProperties().get("code"));
        assertNotNull(standardNotFound.getBody().getProperties().get("timestamp"));

        ResponseEntity<ProblemDetail> fallback500 = handler.handleUnexpectedException(
                new RuntimeException("Sensitive SQL trace that must not leak")
        );
        assertEquals(500, fallback500.getStatusCode().value());
        assertNotNull(fallback500.getBody());
        assertEquals("INTERNAL_SERVER_ERROR", fallback500.getBody().getProperties().get("code"));
        assertNotNull(fallback500.getBody().getProperties().get("timestamp"));
        assertFalse(fallback500.getBody().getDetail().contains("Sensitive SQL"));
    }

    private static AppProperties buildProps(Path baseDir, long minFreeBytes, int maxFiles, long maxTotalBytes) {
        return new AppProperties(
                new AppProperties.Discovery(false, 8081, "", "DISCOVER_ASSIGNMENT_LAN"),
                new AppProperties.Storage(
                        baseDir.toString(),
                        minFreeBytes,
                        maxFiles,
                        maxTotalBytes,
                        DEFAULT_EXTENSIONS
                )
        );
    }

    private static byte[] buildMinimalOoxmlZipBytes() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zos.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Types/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return out.toByteArray();
    }

    private static long countFilesInDir(Path dir) throws IOException {
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.count();
        }
    }
}
