package com.lan.assignment.common.network;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * RFC 9110 / RFC 5987 compliant HTTP/1.1 file download helper supporting:
 * <ul>
 *   <li>Strong {@code ETag} and {@code If-None-Match} conditional validation ({@code 304 Not Modified})</li>
 *   <li>{@code Accept-Ranges: bytes} and single byte-range requests ({@code 206 Partial Content} / {@code 416 Range Not Satisfiable})</li>
 *   <li>RFC 5987 UTF-8 Vietnamese {@code Content-Disposition} with clean ASCII fallback</li>
 *   <li>{@code X-Content-Type-Options: nosniff} and {@code Cache-Control: private, must-revalidate}</li>
 *   <li>64 KiB buffered streaming with on-the-fly SHA-256 integrity verification on full downloads (FC-04.02)</li>
 * </ul>
 */
@Component
public class HttpDownloadHelper {

    public static final int STREAM_BUFFER_SIZE = 64 * 1024; // 64 KiB
    private static final String CACHE_CONTROL_VALUE = "private, must-revalidate";
    private static final String NOSNIFF_HEADER = "X-Content-Type-Options";
    private static final String NOSNIFF_VALUE = "nosniff";
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");

    private static final Logger log = LoggerFactory.getLogger(HttpDownloadHelper.class);

    public record DownloadOutcome(
            int statusCode,
            long bytesWritten,
            boolean integrityVerified,
            boolean integrityMismatch
    ) {
    }

    private sealed interface RangeDecision {
        record FullContent() implements RangeDecision {
        }

        record PartialContent(long start, long end) implements RangeDecision {
        }

        record Unsatisfiable() implements RangeDecision {
        }
    }

    /**
     * Streams {@code filePath} directly to {@link HttpServletResponse} with full HTTP/1.1
     * caching, byte-range resumption, Vietnamese RFC 5987 filename headers, and on-the-fly SHA-256 verification.
     */
    public DownloadOutcome streamFile(
            Path filePath,
            String originalName,
            String expectedSha256,
            long sizeBytes,
            String contentType,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        return streamFile(filePath, originalName, expectedSha256, sizeBytes, contentType, false, request, response);
    }

    /**
     * Streams {@code filePath} directly to {@link HttpServletResponse} with configurable
     * {@code inline} or {@code attachment} {@code Content-Disposition}.
     */
    public DownloadOutcome streamFile(
            Path filePath,
            String originalName,
            String expectedSha256,
            long sizeBytes,
            String contentType,
            boolean inlineDisposition,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        long resolvedSize = sizeBytes >= 0 ? sizeBytes : Files.size(filePath);
        String sanitizedName = sanitizeFilename(originalName);
        String normalizedSha256 = normalizeSha256(expectedSha256);
        String etag = formatStrongEtag(normalizedSha256);
        String contentDisposition = buildContentDisposition(sanitizedName, inlineDisposition);
        String resolvedContentType = (contentType == null || contentType.isBlank())
                ? MediaType.APPLICATION_OCTET_STREAM_VALUE
                : contentType.trim();

        applyCommonHeaders(response, etag, contentDisposition);

        // 1. Conditional GET/HEAD validation: If-None-Match -> 304 Not Modified
        if (etag != null && matchesIfNoneMatch(request, etag)) {
            response.setStatus(HttpServletResponse.SC_NOT_MODIFIED);
            return new DownloadOutcome(HttpServletResponse.SC_NOT_MODIFIED, 0L, false, false);
        }

        boolean headOnly = request != null && "HEAD".equalsIgnoreCase(request.getMethod());

        // 2. Byte-Range evaluation (when Range is present and If-Range is absent or matches strong ETag)
        RangeDecision rangeDecision = evaluateRange(request, etag, resolvedSize);
        if (rangeDecision instanceof RangeDecision.Unsatisfiable) {
            response.setStatus(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE);
            response.setHeader(HttpHeaders.CONTENT_RANGE, "bytes */" + resolvedSize);
            response.setContentLengthLong(0L);
            return new DownloadOutcome(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE, 0L, false, false);
        }

        if (rangeDecision instanceof RangeDecision.PartialContent partial) {
            long sliceLength = partial.end() - partial.start() + 1L;
            response.setStatus(HttpServletResponse.SC_PARTIAL_CONTENT);
            response.setContentType(resolvedContentType);
            response.setHeader(HttpHeaders.CONTENT_RANGE,
                    "bytes " + partial.start() + "-" + partial.end() + "/" + resolvedSize);
            response.setContentLengthLong(sliceLength);

            if (headOnly) {
                return new DownloadOutcome(HttpServletResponse.SC_PARTIAL_CONTENT, 0L, false, false);
            }

            long written = streamByteRange(filePath, partial.start(), sliceLength, response.getOutputStream());
            return new DownloadOutcome(HttpServletResponse.SC_PARTIAL_CONTENT, written, false, false);
        }

        // 3. Full 200 OK download with 64 KiB buffer and on-the-fly SHA-256 verification
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType(resolvedContentType);
        response.setContentLengthLong(resolvedSize);

        if (headOnly) {
            return new DownloadOutcome(HttpServletResponse.SC_OK, 0L, false, false);
        }

        return streamFullWithSha256(filePath, sanitizedName, normalizedSha256, response.getOutputStream());
    }

    /**
     * Spring MVC {@link ResponseEntity} adapter returning a {@link StreamingResponseBody}
     * with the exact same RFC 9110 / RFC 5987 protocol semantics as {@link #streamFile}.
     */
    public ResponseEntity<StreamingResponseBody> buildStreamingResponse(
            Path filePath,
            String originalName,
            String expectedSha256,
            long sizeBytes,
            String contentType,
            HttpServletRequest request
    ) throws IOException {
        long resolvedSize = sizeBytes >= 0 ? sizeBytes : Files.size(filePath);
        String sanitizedName = sanitizeFilename(originalName);
        String normalizedSha256 = normalizeSha256(expectedSha256);
        String etag = formatStrongEtag(normalizedSha256);
        String contentDisposition = buildContentDisposition(sanitizedName);
        String resolvedContentType = (contentType == null || contentType.isBlank())
                ? MediaType.APPLICATION_OCTET_STREAM_VALUE
                : contentType.trim();

        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.ACCEPT_RANGES, "bytes");
        if (etag != null) {
            headers.set(HttpHeaders.ETAG, etag);
        }
        headers.set(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL_VALUE);
        headers.set(NOSNIFF_HEADER, NOSNIFF_VALUE);
        headers.set(HttpHeaders.CONTENT_DISPOSITION, contentDisposition);

        if (etag != null && matchesIfNoneMatch(request, etag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .headers(headers)
                    .build();
        }

        RangeDecision rangeDecision = evaluateRange(request, etag, resolvedSize);
        if (rangeDecision instanceof RangeDecision.Unsatisfiable) {
            headers.set(HttpHeaders.CONTENT_RANGE, "bytes */" + resolvedSize);
            headers.setContentLength(0L);
            return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                    .headers(headers)
                    .build();
        }

        if (rangeDecision instanceof RangeDecision.PartialContent partial) {
            long sliceLength = partial.end() - partial.start() + 1L;
            headers.set(HttpHeaders.CONTENT_TYPE, resolvedContentType);
            headers.set(HttpHeaders.CONTENT_RANGE,
                    "bytes " + partial.start() + "-" + partial.end() + "/" + resolvedSize);
            headers.setContentLength(sliceLength);
            StreamingResponseBody body = out -> streamByteRange(filePath, partial.start(), sliceLength, out);
            return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                    .headers(headers)
                    .body(body);
        }

        headers.set(HttpHeaders.CONTENT_TYPE, resolvedContentType);
        headers.setContentLength(resolvedSize);
        StreamingResponseBody body = out -> streamFullWithSha256(filePath, sanitizedName, normalizedSha256, out);
        return ResponseEntity.ok()
                .headers(headers)
                .body(body);
    }

    /**
     * Formats a normalized SHA-256 hex digest as a strong HTTP ETag: {@code "<sha256>"}.
     */
    public static String formatStrongEtag(String expectedSha256) {
        String normalized = normalizeSha256(expectedSha256);
        return normalized == null ? null : "\"" + normalized + "\"";
    }

    /**
     * Builds an RFC 5987 / RFC 6266 compliant {@code Content-Disposition} header supporting
     * UTF-8 Vietnamese filenames alongside a de-accented ASCII fallback.
     */
    public static String buildContentDisposition(String originalName) {
        return buildContentDisposition(originalName, false);
    }

    public static String buildContentDisposition(String originalName, boolean inline) {
        String sanitized = sanitizeFilename(originalName);
        String asciiFallback = toAsciiFallbackFilename(sanitized);
        String encodedUtf8 = encodeRfc5987Value(sanitized);
        String dispositionType = inline ? "inline" : "attachment";
        return dispositionType + "; filename=\"" + asciiFallback + "\"; filename*=UTF-8''" + encodedUtf8;
    }

    private static void applyCommonHeaders(
            HttpServletResponse response,
            String etag,
            String contentDisposition
    ) {
        response.setHeader(HttpHeaders.ACCEPT_RANGES, "bytes");
        if (etag != null) {
            response.setHeader(HttpHeaders.ETAG, etag);
        }
        response.setHeader(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL_VALUE);
        response.setHeader(NOSNIFF_HEADER, NOSNIFF_VALUE);
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, contentDisposition);
    }

    private static boolean matchesIfNoneMatch(HttpServletRequest request, String strongEtag) {
        if (request == null || strongEtag == null) {
            return false;
        }
        Enumeration<String> headerValues = request.getHeaders(HttpHeaders.IF_NONE_MATCH);
        if (headerValues != null && headerValues.hasMoreElements()) {
            while (headerValues.hasMoreElements()) {
                if (headerValueMatchesEtag(headerValues.nextElement(), strongEtag)) {
                    return true;
                }
            }
            return false;
        }
        String single = request.getHeader(HttpHeaders.IF_NONE_MATCH);
        return single != null && headerValueMatchesEtag(single, strongEtag);
    }

    private static boolean headerValueMatchesEtag(String headerValue, String strongEtag) {
        if (headerValue == null || headerValue.isBlank()) {
            return false;
        }
        String trimmed = headerValue.trim();
        if ("*".equals(trimmed)) {
            return true;
        }
        for (String rawToken : trimmed.split(",")) {
            String token = rawToken.trim();
            if ("*".equals(token)) {
                return true;
            }
            // RFC 9110 section 13.1.2: If-None-Match uses weak comparison
            if (token.startsWith("W/") || token.startsWith("w/")) {
                token = token.substring(2).trim();
            }
            if (strongEtag.equalsIgnoreCase(token)) {
                return true;
            }
        }
        return false;
    }

    private static RangeDecision evaluateRange(
            HttpServletRequest request,
            String strongEtag,
            long sizeBytes
    ) {
        if (request == null) {
            return new RangeDecision.FullContent();
        }
        String rangeHeader = request.getHeader(HttpHeaders.RANGE);
        if (rangeHeader == null || rangeHeader.isBlank()) {
            return new RangeDecision.FullContent();
        }

        // RFC 9110 section 13.1.5: process Range only when If-Range is absent or matches strong ETag
        String ifRange = request.getHeader(HttpHeaders.IF_RANGE);
        if (ifRange != null && !ifRange.isBlank()) {
            if (strongEtag == null || !strongEtag.equals(ifRange.trim())) {
                return new RangeDecision.FullContent();
            }
        }

        String trimmed = rangeHeader.trim();
        if (trimmed.length() <= 6 || !trimmed.regionMatches(true, 0, "bytes=", 0, 6)) {
            return new RangeDecision.Unsatisfiable();
        }

        if (sizeBytes <= 0) {
            return new RangeDecision.Unsatisfiable();
        }

        String spec = trimmed.substring(6).trim();
        if (spec.isEmpty() || spec.contains(",")) {
            return new RangeDecision.Unsatisfiable();
        }

        int dashIdx = spec.indexOf('-');
        if (dashIdx < 0 || dashIdx != spec.lastIndexOf('-')) {
            return new RangeDecision.Unsatisfiable();
        }

        String left = spec.substring(0, dashIdx).trim();
        String right = spec.substring(dashIdx + 1).trim();
        if (left.isEmpty() && right.isEmpty()) {
            return new RangeDecision.Unsatisfiable();
        }

        try {
            if (left.isEmpty()) {
                // Suffix byte-range-spec: bytes=-suffixLen
                long suffixLen = Long.parseLong(right);
                if (suffixLen <= 0) {
                    return new RangeDecision.Unsatisfiable();
                }
                long start = Math.max(0L, sizeBytes - suffixLen);
                return new RangeDecision.PartialContent(start, sizeBytes - 1L);
            }

            long start = Long.parseLong(left);
            if (start < 0 || start >= sizeBytes) {
                return new RangeDecision.Unsatisfiable();
            }

            if (right.isEmpty()) {
                // Open-ended range: bytes=start-
                return new RangeDecision.PartialContent(start, sizeBytes - 1L);
            }

            long requestedEnd = Long.parseLong(right);
            if (start > requestedEnd) {
                return new RangeDecision.Unsatisfiable();
            }

            long clampedEnd = Math.min(requestedEnd, sizeBytes - 1L);
            return new RangeDecision.PartialContent(start, clampedEnd);
        } catch (NumberFormatException ex) {
            return new RangeDecision.Unsatisfiable();
        }
    }

    private static long streamByteRange(
            Path filePath,
            long startOffset,
            long sliceLength,
            OutputStream out
    ) throws IOException {
        byte[] arrayBuffer = new byte[STREAM_BUFFER_SIZE];
        ByteBuffer byteBuffer = ByteBuffer.wrap(arrayBuffer);
        long position = startOffset;
        long remaining = sliceLength;
        long totalWritten = 0L;

        try (FileChannel channel = FileChannel.open(filePath, StandardOpenOption.READ)) {
            while (remaining > 0) {
                byteBuffer.clear();
                int toRead = (int) Math.min(STREAM_BUFFER_SIZE, remaining);
                byteBuffer.limit(toRead);
                int read = channel.read(byteBuffer, position);
                if (read < 0) {
                    break;
                }
                out.write(arrayBuffer, 0, read);
                position += read;
                remaining -= read;
                totalWritten += read;
            }
        }
        out.flush();
        return totalWritten;
    }

    private static DownloadOutcome streamFullWithSha256(
            Path filePath,
            String displayFilename,
            String expectedSha256,
            OutputStream out
    ) throws IOException {
        MessageDigest digest = expectedSha256 != null ? newSha256Digest() : null;
        byte[] buffer = new byte[STREAM_BUFFER_SIZE];
        long totalWritten = 0L;

        try (InputStream in = Files.newInputStream(filePath, StandardOpenOption.READ)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                if (digest != null) {
                    digest.update(buffer, 0, read);
                }
                out.write(buffer, 0, read);
                totalWritten += read;
            }
        }
        out.flush();

        if (digest == null) {
            return new DownloadOutcome(HttpServletResponse.SC_OK, totalWritten, false, false);
        }

        String actualSha256 = HexFormat.of().formatHex(digest.digest());
        if (!actualSha256.equalsIgnoreCase(expectedSha256)) {
            log.error("SHA-256 integrity mismatch on full download for '{}' (path={}): expected={}, actual={}, bytesStreamed={}",
                    displayFilename, filePath, expectedSha256, actualSha256, totalWritten);
            return new DownloadOutcome(HttpServletResponse.SC_OK, totalWritten, false, true);
        }

        return new DownloadOutcome(HttpServletResponse.SC_OK, totalWritten, true, false);
    }

    private static MessageDigest newSha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 MessageDigest unavailable", ex);
        }
    }

    private static String normalizeSha256(String rawSha256) {
        if (rawSha256 == null) {
            return null;
        }
        String trimmed = rawSha256.trim();
        if (trimmed.length() >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            trimmed = trimmed.substring(1, trimmed.length() - 1).trim();
        }
        return trimmed.isEmpty() ? null : trimmed.toLowerCase(Locale.ROOT);
    }

    private static String sanitizeFilename(String originalName) {
        if (originalName == null || originalName.isBlank()) {
            return "download.bin";
        }
        String cleaned = originalName
                .replace('\r', '_')
                .replace('\n', '_')
                .replace('/', '_')
                .replace('\\', '_')
                .trim();
        return cleaned.isEmpty() ? "download.bin" : cleaned;
    }

    private static String toAsciiFallbackFilename(String filename) {
        String vietnameseReplaced = filename
                .replace('đ', 'd')
                .replace('Đ', 'D');
        String decomposed = Normalizer.normalize(vietnameseReplaced, Normalizer.Form.NFD);
        String withoutAccents = COMBINING_MARKS.matcher(decomposed).replaceAll("");

        StringBuilder sb = new StringBuilder(withoutAccents.length());
        for (int i = 0; i < withoutAccents.length(); i++) {
            char ch = withoutAccents.charAt(i);
            if (ch >= 0x20 && ch < 0x7F && ch != '"' && ch != '\\' && ch != ';') {
                sb.append(ch);
            } else {
                sb.append('_');
            }
        }
        String fallback = sb.toString().trim();
        return fallback.isEmpty() ? "download.bin" : fallback;
    }

    private static String encodeRfc5987Value(String value) {
        byte[] utf8 = value.getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder(utf8.length * 2);
        for (byte b : utf8) {
            int unsigned = b & 0xFF;
            if (isRfc5987Unreserved(unsigned)) {
                sb.append((char) unsigned);
            } else {
                sb.append('%');
                sb.append(Character.toUpperCase(Character.forDigit((unsigned >> 4) & 0x0F, 16)));
                sb.append(Character.toUpperCase(Character.forDigit(unsigned & 0x0F, 16)));
            }
        }
        return sb.toString();
    }

    private static boolean isRfc5987Unreserved(int ch) {
        return (ch >= 'A' && ch <= 'Z')
                || (ch >= 'a' && ch <= 'z')
                || (ch >= '0' && ch <= '9')
                || ch == '-'
                || ch == '.'
                || ch == '_'
                || ch == '~';
    }
}
