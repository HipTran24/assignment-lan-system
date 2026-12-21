/**
 * Tien ich kiem tra tep nop bai (client-side) va sinh UUIDv4 ClientRequestId.
 * Dong bo 100% voi cau hinh backend (application.yml):
 * - 1..5 tep moi lan nop
 * - Tong dung luong <= 50 MiB (52,428,800 bytes)
 * - Khong chap nhan tep rong (0 byte)
 * - Duoi tep thuoc danh sach bai tap hoac whitelist mac dinh cua server
 */

export const DEFAULT_MAX_FILES = 5;
export const DEFAULT_MAX_TOTAL_BYTES = 50 * 1024 * 1024; // 52,428,800 bytes (50 MiB)

export const DEFAULT_ALLOWED_EXTENSIONS: readonly string[] = [
  'pdf',
  'doc',
  'docx',
  'xls',
  'xlsx',
  'ppt',
  'pptx',
  'txt',
  'md',
  'csv',
  'zip',
  'java',
  'py',
  'c',
  'cpp',
  'sql',
  'png',
  'jpg',
];

export interface FileValidationOptions {
  allowedExtensions?: readonly string[];
  maxFiles?: number;
  maxTotalBytes?: number;
}

export interface FileValidationResult {
  ok: boolean;
  errors: string[];
  totalBytes: number;
  effectiveExtensions: string[];
}

export function normalizeExtensions(extensions?: readonly string[]): string[] {
  const source =
    extensions && extensions.length > 0 ? extensions : DEFAULT_ALLOWED_EXTENSIONS;
  const normalized = source
    .map((ext) => ext.trim().toLowerCase().replace(/^\.+/, ''))
    .filter((ext) => ext.length > 0);
  return Array.from(new Set(normalized));
}

export function extractFileExtension(fileName: string): string | null {
  const trimmed = fileName.trim();
  const lastDot = trimmed.lastIndexOf('.');
  if (lastDot <= 0 || lastDot === trimmed.length - 1) {
    return null;
  }
  return trimmed.slice(lastDot + 1).toLowerCase();
}

export function formatFileSize(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes < 0) return '0 B';
  if (bytes >= 1024 ** 3) return `${(bytes / 1024 ** 3).toFixed(2)} GiB`;
  if (bytes >= 1024 ** 2) return `${(bytes / 1024 ** 2).toFixed(2)} MiB`;
  if (bytes >= 1024) return `${(bytes / 1024).toFixed(1)} KiB`;
  return `${bytes} B`;
}

export function validateSelectedFiles(
  files: readonly Pick<File, 'name' | 'size'>[],
  options: FileValidationOptions = {},
): FileValidationResult {
  const maxFiles = options.maxFiles ?? DEFAULT_MAX_FILES;
  const maxTotalBytes = options.maxTotalBytes ?? DEFAULT_MAX_TOTAL_BYTES;
  const effectiveExtensions = normalizeExtensions(options.allowedExtensions);
  const allowedSet = new Set(effectiveExtensions);
  const errors: string[] = [];

  if (files.length > maxFiles) {
    errors.push(
      `Chỉ được chọn tối đa ${maxFiles} tệp cho mỗi lần nộp (hiện chọn ${files.length} tệp).`,
    );
  }

  let totalBytes = 0;
  const emptyFiles: string[] = [];
  const invalidExtFiles: string[] = [];

  for (const file of files) {
    totalBytes += file.size;
    if (file.size <= 0) {
      emptyFiles.push(file.name);
    }
    const ext = extractFileExtension(file.name);
    if (!ext || !allowedSet.has(ext)) {
      invalidExtFiles.push(file.name);
    }
  }

  if (emptyFiles.length > 0) {
    errors.push(`Không chấp nhận tệp rỗng (0 byte): ${emptyFiles.join(', ')}.`);
  }

  if (invalidExtFiles.length > 0) {
    errors.push(
      `Định dạng tệp không được phép (${invalidExtFiles.join(', ')}). Chỉ chấp nhận: ${effectiveExtensions
        .map((e) => `.${e}`)
        .join(', ')}.`,
    );
  }

  if (totalBytes > maxTotalBytes) {
    errors.push(
      `Tổng dung lượng tệp (${formatFileSize(totalBytes)}) vượt quá giới hạn cho phép (${formatFileSize(maxTotalBytes)}).`,
    );
  }

  return {
    ok: errors.length === 0,
    errors,
    totalBytes,
    effectiveExtensions,
  };
}

/**
 * Sinh UUIDv4 chuan RFC 4122 de lam ClientRequestId chong nop trung (Idempotency).
 * Ho tro ca ngu canh HTTP LAN khong co crypto.randomUUID (non-secure context http://192.168.x.x:8080).
 */
export function generateUuidV4(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }

  const bytes = new Uint8Array(16);
  if (typeof crypto !== 'undefined' && typeof crypto.getRandomValues === 'function') {
    crypto.getRandomValues(bytes);
  } else {
    for (let i = 0; i < 16; i++) {
      bytes[i] = Math.floor(Math.random() * 256);
    }
  }

  // RFC 4122 version 4 & variant 10xx
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;

  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0'));
  return [
    hex.slice(0, 4).join(''),
    hex.slice(4, 6).join(''),
    hex.slice(6, 8).join(''),
    hex.slice(8, 10).join(''),
    hex.slice(10, 16).join(''),
  ].join('-');
}
