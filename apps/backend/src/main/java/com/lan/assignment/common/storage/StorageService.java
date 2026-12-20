package com.lan.assignment.common.storage;

import com.lan.assignment.common.config.AppProperties;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Quan ly kho tep cuc bo da nen tang (Windows & macOS) bang java.nio.file.Path.
 * Thu muc tmp va storage phai nam cung phan vung o dia de ATOMIC_MOVE dat O(1).
 */
@Service
public class StorageService {

    private final Path baseDir;
    private final Path tmpDir;
    private final Path storageDir;
    private final long minFreeBytes;

    public StorageService(AppProperties props) throws IOException {
        this.baseDir = Path.of(props.storage().baseDir()).toAbsolutePath().normalize();
        this.tmpDir = this.baseDir.resolve("tmp");
        this.storageDir = this.baseDir.resolve("storage");
        this.minFreeBytes = props.storage().minFreeBytes();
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

    public String generateStorageKey() {
        LocalDate today = LocalDate.now();
        return String.format("%04d/%02d/%s", today.getYear(), today.getMonthValue(), UUID.randomUUID());
    }

    public Path resolveStoragePath(String storageKey) {
        Path resolved = storageDir.resolve(storageKey).normalize();
        if (!resolved.startsWith(storageDir)) {
            throw new SecurityException("Invalid storage key (path traversal blocked)");
        }
        return resolved;
    }

    public Path moveAtomicallyFromTmp(Path tempFile, String storageKey) throws IOException {
        Path target = resolveStoragePath(storageKey);
        Files.createDirectories(target.getParent());
        return Files.move(tempFile, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
}
