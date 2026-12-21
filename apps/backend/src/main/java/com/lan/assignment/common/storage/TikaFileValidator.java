package com.lan.assignment.common.storage;

import com.lan.assignment.common.config.AppProperties;
import com.lan.assignment.common.error.ApiException;
import org.apache.tika.Tika;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.TikaCoreProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Xac thuc loai tep thuc te bang Apache Tika 3.x + magic bytes dau tep (khong bao gio giai nen archive).
 * Chan triet de tep thuc thi/script gia danh duoi tep hop le (415 UNSUPPORTED_MEDIA_TYPE).
 */
@Component
public class TikaFileValidator {

    private static final int HEADER_INSPECTION_BYTES = 8 * 1024; // 8 KiB
    private static final int PDF_HEADER_SEARCH_LIMIT = 1024;

    private static final List<String> FALLBACK_ALLOWED_EXTENSIONS = List.of(
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
            "txt", "md", "csv", "zip", "java", "py", "c", "cpp", "sql", "png", "jpg"
    );

    private static final Set<String> DANGEROUS_MIMES = Set.of(
            "application/x-msdownload",
            "application/x-dosexec",
            "application/x-msdos-program",
            "application/x-msi",
            "application/x-executable",
            "application/x-elf",
            "application/x-object",
            "application/x-coredump",
            "application/x-sharedlib",
            "application/x-mach-binary",
            "application/x-mach-o",
            "application/x-sh",
            "application/x-csh",
            "application/x-bat",
            "application/java-vm"
    );

    private static final Set<String> OOXML_EXTENSIONS = Set.of("docx", "xlsx", "pptx");
    private static final Set<String> LEGACY_OFFICE_EXTENSIONS = Set.of("doc", "xls", "ppt");
    private static final Set<String> TEXT_SOURCE_EXTENSIONS = Set.of(
            "txt", "md", "csv", "java", "py", "c", "cpp", "sql",
            "h", "hpp", "js", "ts", "json", "xml", "html", "css", "yml", "yaml"
    );

    private static final byte[] PDF_SIGNATURE = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PNG_SIGNATURE = new byte[]{
            (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A
    };
    private static final byte[] OLE2_SIGNATURE = new byte[]{
            (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0,
            (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1
    };

    private final Tika tika = new Tika();
    private final Set<String> defaultAllowedExtensions;

    public TikaFileValidator(AppProperties props) {
        List<String> configured = (props != null && props.storage() != null && props.storage().defaultAllowedExtensions() != null)
                ? props.storage().defaultAllowedExtensions()
                : FALLBACK_ALLOWED_EXTENSIONS;
        Set<String> normalized = normalizeExtensions(configured);
        this.defaultAllowedExtensions = normalized.isEmpty()
                ? normalizeExtensions(FALLBACK_ALLOWED_EXTENSIONS)
                : normalized;
    }

    public Set<String> resolveAllowedExtensions(Collection<String> customAllowedExtensions) {
        Set<String> custom = normalizeExtensions(customAllowedExtensions);
        return custom.isEmpty() ? defaultAllowedExtensions : custom;
    }

    public StagedFile validate(StagedFile stagedFile) {
        return validate(stagedFile, null);
    }

    public StagedFile validate(StagedFile stagedFile, Collection<String> allowedExtensions) {
        if (stagedFile == null) {
            throw unsupported("Tệp kiểm tra không hợp lệ.");
        }
        String detectedMime = validate(stagedFile.tempPath(), stagedFile.originalName(), allowedExtensions);
        return stagedFile.withDetectedMimeType(detectedMime);
    }

    public String validate(Path tempPath, String originalName) {
        return validate(tempPath, originalName, null);
    }

    public String validate(Path tempPath, String originalName, Collection<String> allowedExtensions) {
        if (tempPath == null || !Files.isRegularFile(tempPath)) {
            throw unsupported("Không tìm thấy tệp tạm để xác thực nội dung.");
        }
        if (originalName == null || originalName.isBlank()) {
            throw unsupported("Tên tệp không hợp lệ.");
        }

        String extension = extractExtension(originalName);
        Set<String> effectiveAllowed = resolveAllowedExtensions(allowedExtensions);
        if (extension.isEmpty() || !effectiveAllowed.contains(extension)) {
            throw unsupported("Định dạng tệp không nằm trong danh sách cho phép: "
                    + (extension.isEmpty() ? "(không có phần mở rộng)" : "." + extension));
        }

        byte[] header;
        String magicMime;
        String detectedMime;
        try {
            header = readHeader(tempPath, HEADER_INSPECTION_BYTES);
            if (header.length == 0) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_FILE", "Tệp tải lên rỗng (0 byte).");
            }

            try (InputStream in = new BufferedInputStream(Files.newInputStream(tempPath))) {
                magicMime = normalizeMime(tika.detect(in));
            }

            Metadata metadata = new Metadata();
            metadata.set(TikaCoreProperties.RESOURCE_NAME_KEY, originalName);
            try (InputStream in = new BufferedInputStream(Files.newInputStream(tempPath))) {
                detectedMime = normalizeMime(tika.detect(in, metadata));
            }
        } catch (IOException e) {
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "STORAGE_IO_ERROR",
                    "Không thể đọc tệp tạm để kiểm tra định dạng thực tế."
            );
        }

        // 1. Luon chan ma doc/tep nhi phan thuc thi & script nguy hiem bat ke phan mo rong
        if (hasExecutableMagic(header)
                || DANGEROUS_MIMES.contains(magicMime)
                || DANGEROUS_MIMES.contains(detectedMime)) {
            throw unsupported("Tệp chứa mã thực thi hoặc định dạng nguy hiểm bị từ chối: " + originalName);
        }

        // 2. Doi chieu magic bytes + MIME thuc te theo tung nhom dinh dang
        validateFormatCompatibility(extension, header, magicMime, detectedMime, originalName);

        return detectedMime;
    }

    private void validateFormatCompatibility(
            String extension,
            byte[] header,
            String magicMime,
            String detectedMime,
            String originalName
    ) {
        if ("pdf".equals(extension)) {
            if (!"application/pdf".equals(magicMime)
                    || !"application/pdf".equals(detectedMime)
                    || !containsSignatureWithin(header, PDF_SIGNATURE, PDF_HEADER_SEARCH_LIMIT)) {
                throw unsupported("Nội dung tệp không phải tài liệu PDF hợp lệ: " + originalName);
            }
            return;
        }

        if ("png".equals(extension)) {
            if (!"image/png".equals(magicMime)
                    || !"image/png".equals(detectedMime)
                    || !startsWith(header, PNG_SIGNATURE)) {
                throw unsupported("Nội dung tệp không phải ảnh PNG hợp lệ: " + originalName);
            }
            return;
        }

        if ("jpg".equals(extension) || "jpeg".equals(extension)) {
            if (!"image/jpeg".equals(magicMime)
                    || !"image/jpeg".equals(detectedMime)
                    || !hasJpegMagic(header)) {
                throw unsupported("Nội dung tệp không phải ảnh JPEG hợp lệ: " + originalName);
            }
            return;
        }

        if ("zip".equals(extension)) {
            if (!hasZipMagic(header) || !isZipMime(magicMime) || !isZipMime(detectedMime)) {
                throw unsupported("Nội dung tệp không phải kho lưu trữ ZIP hợp lệ: " + originalName);
            }
            return;
        }

        if (OOXML_EXTENSIONS.contains(extension)) {
            if (!hasZipLocalFileHeader(header)
                    || !(isZipMime(magicMime) || isOoxmlMime(magicMime))
                    || !(isOoxmlMime(detectedMime) || isZipMime(detectedMime))) {
                throw unsupported("Nội dung tệp không phải tài liệu Office (OOXML) hợp lệ: " + originalName);
            }
            return;
        }

        if (LEGACY_OFFICE_EXTENSIONS.contains(extension)) {
            if (!startsWith(header, OLE2_SIGNATURE)
                    || !isLegacyOfficeMime(magicMime)
                    || !isLegacyOfficeMime(detectedMime)) {
                throw unsupported("Nội dung tệp không phải tài liệu Microsoft Office (OLE2) hợp lệ: " + originalName);
            }
            return;
        }

        if (TEXT_SOURCE_EXTENSIONS.contains(extension)) {
            if (containsNullByte(header) || !isTextCompatibleMime(magicMime) || !isTextCompatibleMime(detectedMime)) {
                throw unsupported("Tệp văn bản/mã nguồn chứa dữ liệu nhị phân không hợp lệ: " + originalName);
            }
            return;
        }

        // Dinh dang tuy chinh do giao vien cau hinh them: khong chap nhan magic octet-stream gia danh
        if ("application/octet-stream".equals(magicMime) && !"application/octet-stream".equals(detectedMime)) {
            throw unsupported("Nội dung thực tế của tệp không khớp với phần mở rộng ." + extension + ": " + originalName);
        }
    }

    private static byte[] readHeader(Path path, int maxBytes) throws IOException {
        byte[] buf = new byte[maxBytes];
        int offset = 0;
        try (InputStream in = Files.newInputStream(path)) {
            while (offset < maxBytes) {
                int read = in.read(buf, offset, maxBytes - offset);
                if (read == -1) {
                    break;
                }
                offset += read;
            }
        }
        if (offset == maxBytes) {
            return buf;
        }
        byte[] trimmed = new byte[offset];
        System.arraycopy(buf, 0, trimmed, 0, offset);
        return trimmed;
    }

    private static boolean hasExecutableMagic(byte[] header) {
        // Windows PE / DOS MZ
        if (header.length >= 2 && header[0] == 'M' && header[1] == 'Z') {
            return true;
        }
        // Linux/Unix ELF: 0x7F 'E' 'L' 'F'
        if (header.length >= 4
                && header[0] == 0x7F
                && header[1] == 'E'
                && header[2] == 'L'
                && header[3] == 'F') {
            return true;
        }
        // macOS Mach-O (32/64-bit, big/little-endian) & Universal fat binary / Java .class (CAFEBABE)
        if (header.length >= 4) {
            int magic = ((header[0] & 0xFF) << 24)
                    | ((header[1] & 0xFF) << 16)
                    | ((header[2] & 0xFF) << 8)
                    | (header[3] & 0xFF);
            return magic == 0xFEEDFACE
                    || magic == 0xCEFAEDFE
                    || magic == 0xFEEDFACF
                    || magic == 0xCFFAEDFE
                    || magic == 0xCAFEBABE
                    || magic == 0xBEBAFECA
                    || magic == 0xCAFEBABF
                    || magic == 0xBFBAFECA;
        }
        return false;
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (data.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean containsSignatureWithin(byte[] data, byte[] signature, int maxSearchBytes) {
        int limit = Math.min(data.length, maxSearchBytes) - signature.length;
        for (int i = 0; i <= limit; i++) {
            boolean match = true;
            for (int j = 0; j < signature.length; j++) {
                if (data[i + j] != signature[j]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasJpegMagic(byte[] header) {
        return header.length >= 3
                && (header[0] & 0xFF) == 0xFF
                && (header[1] & 0xFF) == 0xD8
                && (header[2] & 0xFF) == 0xFF;
    }

    private static boolean hasZipLocalFileHeader(byte[] header) {
        return header.length >= 4
                && header[0] == 'P'
                && header[1] == 'K'
                && header[2] == 0x03
                && header[3] == 0x04;
    }

    private static boolean hasZipMagic(byte[] header) {
        if (header.length < 4 || header[0] != 'P' || header[1] != 'K') {
            return false;
        }
        return (header[2] == 0x03 && header[3] == 0x04)
                || (header[2] == 0x05 && header[3] == 0x06)
                || (header[2] == 0x07 && header[3] == 0x08);
    }

    private static boolean containsNullByte(byte[] header) {
        for (byte b : header) {
            if (b == 0x00) {
                return true;
            }
        }
        return false;
    }

    private static boolean isZipMime(String mime) {
        return "application/zip".equals(mime)
                || "application/x-zip-compressed".equals(mime);
    }

    private static boolean isOoxmlMime(String mime) {
        return "application/x-tika-ooxml".equals(mime)
                || mime.startsWith("application/vnd.openxmlformats-officedocument.");
    }

    private static boolean isLegacyOfficeMime(String mime) {
        return "application/x-tika-msoffice".equals(mime)
                || "application/msword".equals(mime)
                || "application/vnd.ms-excel".equals(mime)
                || "application/vnd.ms-powerpoint".equals(mime)
                || mime.startsWith("application/vnd.ms-");
    }

    private static boolean isTextCompatibleMime(String mime) {
        return mime.startsWith("text/")
                || "application/json".equals(mime)
                || "application/xml".equals(mime)
                || "application/sql".equals(mime)
                || "application/javascript".equals(mime)
                || "application/x-javascript".equals(mime);
    }

    private static String normalizeMime(String rawMime) {
        if (rawMime == null) {
            return "application/octet-stream";
        }
        int semicolon = rawMime.indexOf(';');
        String base = (semicolon >= 0) ? rawMime.substring(0, semicolon) : rawMime;
        return base.trim().toLowerCase(Locale.ROOT);
    }

    private static String extractExtension(String filename) {
        int lastSlash = Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\'));
        String base = (lastSlash >= 0) ? filename.substring(lastSlash + 1) : filename;
        int dot = base.lastIndexOf('.');
        if (dot <= 0 || dot == base.length() - 1) {
            return "";
        }
        return base.substring(dot + 1).trim().toLowerCase(Locale.ROOT);
    }

    private static Set<String> normalizeExtensions(Collection<String> extensions) {
        if (extensions == null || extensions.isEmpty()) {
            return Set.of();
        }
        Set<String> set = new LinkedHashSet<>();
        for (String ext : extensions) {
            if (ext == null) {
                continue;
            }
            String cleaned = ext.trim().toLowerCase(Locale.ROOT);
            while (cleaned.startsWith(".")) {
                cleaned = cleaned.substring(1).trim();
            }
            if (!cleaned.isEmpty()) {
                set.add(cleaned);
            }
        }
        return Collections.unmodifiableSet(set);
    }

    private static ApiException unsupported(String message) {
        return new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", message);
    }
}
