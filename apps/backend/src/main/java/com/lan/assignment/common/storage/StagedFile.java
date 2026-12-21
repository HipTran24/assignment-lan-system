package com.lan.assignment.common.storage;

import java.nio.file.Path;

/**
 * Thong tin tep da duoc stream mot luot (single-pass 64 KiB + SHA-256) vao thu muc tam data/tmp
 * truoc khi kiem tra noi dung Tika va ATOMIC_MOVE sang data/storage.
 */
public record StagedFile(
        Path tempPath,
        String originalName,
        String extension,
        long sizeBytes,
        String sha256,
        String detectedMimeType
) {
    public StagedFile withDetectedMimeType(String newDetectedMimeType) {
        return new StagedFile(
                this.tempPath,
                this.originalName,
                this.extension,
                this.sizeBytes,
                this.sha256,
                newDetectedMimeType
        );
    }
}
