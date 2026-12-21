import { useCallback, useId, useMemo, useRef, useState } from 'react';
import {
  CheckCircle2,
  CloudUpload,
  FileText,
  Info,
  KeyRound,
  Upload,
  X,
} from 'lucide-react';
import {
  parseProblemDetail,
  type ApiProblemDetail,
} from '../../api/problemDetail';
import { ErrorPanel } from './ErrorPanel';
import {
  DEFAULT_MAX_FILES,
  DEFAULT_MAX_TOTAL_BYTES,
  formatFileSize,
  generateUuidV4,
  normalizeExtensions,
  validateSelectedFiles,
} from './fileValidation';

export interface MultiFileDropzoneProps {
  allowedExtensions?: readonly string[];
  maxFiles?: number;
  maxTotalBytes?: number;
  disabled?: boolean;
  disabledMessage?: string;
  submitLabel?: string;
  onDismiss?: () => void;
  onSubmit: (
    files: File[],
    clientRequestId: string,
    onProgress: (percent: number) => void,
  ) => Promise<void>;
  onSuccess?: (clientRequestId: string) => void;
}

/**
 * Component keo tha & nop nhieu tep (1..5 tep, tong <= 50 MiB, loc duoi tep,
 * thanh tien do upload, tu dong sinh UUIDv4 ClientRequestId chong nop trung).
 * Giu nguyen ClientRequestId neu lan nop bi loi mang de retry an toan (Idempotency),
 * va sinh UUIDv4 moi ngay khi thay doi danh sach tep hoac sau khi nop thanh cong.
 */
export function MultiFileDropzone({
  allowedExtensions,
  maxFiles = DEFAULT_MAX_FILES,
  maxTotalBytes = DEFAULT_MAX_TOTAL_BYTES,
  disabled = false,
  disabledMessage = 'Bài tập đã đóng nhận bài hoặc bị khóa.',
  submitLabel,
  onDismiss,
  onSubmit,
  onSuccess,
}: MultiFileDropzoneProps) {
  const inputId = useId();
  const fileInputRef = useRef<HTMLInputElement>(null);

  const [files, setFiles] = useState<File[]>([]);
  const [clientRequestId, setClientRequestId] = useState<string>(() =>
    generateUuidV4(),
  );
  const [dragActive, setDragActive] = useState(false);
  const [validationError, setValidationError] = useState<string | null>(null);
  const [submitError, setSubmitError] = useState<ApiProblemDetail | null>(null);
  const [uploading, setUploading] = useState(false);
  const [progress, setProgress] = useState(0);
  const [successMessage, setSuccessMessage] = useState<string | null>(null);

  const effectiveExtensions = useMemo(
    () => normalizeExtensions(allowedExtensions),
    [allowedExtensions],
  );

  const totalBytes = useMemo(
    () => files.reduce((sum, f) => sum + f.size, 0),
    [files],
  );

  const usagePercent = Math.min(
    100,
    Math.round((totalBytes / maxTotalBytes) * 100),
  );

  const acceptAttr = useMemo(
    () => effectiveExtensions.map((ext) => `.${ext}`).join(','),
    [effectiveExtensions],
  );

  const applyNextFiles = useCallback(
    (incoming: File[], mode: 'append' | 'replace' = 'append') => {
      if (disabled || uploading) return;

      const candidate = mode === 'append' ? [...files, ...incoming] : incoming;

      // Loai bo tep trung ten + kich thuoc + lastModified khi keo tha lap
      const deduped: File[] = [];
      const seen = new Set<string>();
      for (const f of candidate) {
        const key = `${f.name}::${f.size}::${f.lastModified}`;
        if (!seen.has(key)) {
          seen.add(key);
          deduped.push(f);
        }
      }

      const check = validateSelectedFiles(deduped, {
        allowedExtensions: effectiveExtensions,
        maxFiles,
        maxTotalBytes,
      });

      setSubmitError(null);
      setSuccessMessage(null);

      if (!check.ok) {
        setValidationError(check.errors.join(' '));
        return;
      }

      setValidationError(null);
      setFiles(deduped);
      setProgress(0);
      // Moi lan thay doi bo tep nop -> cap UUIDv4 ClientRequestId moi
      setClientRequestId(generateUuidV4());
    },
    [disabled, uploading, files, effectiveExtensions, maxFiles, maxTotalBytes],
  );

  const removeFileAt = (index: number) => {
    if (disabled || uploading) return;
    const next = files.filter((_, i) => i !== index);
    setFiles(next);
    setValidationError(null);
    setSubmitError(null);
    setSuccessMessage(null);
    setProgress(0);
    setClientRequestId(generateUuidV4());
  };

  const handleSubmit = async () => {
    if (disabled || uploading || files.length === 0) return;

    const check = validateSelectedFiles(files, {
      allowedExtensions: effectiveExtensions,
      maxFiles,
      maxTotalBytes,
    });
    if (!check.ok) {
      setValidationError(check.errors.join(' '));
      return;
    }

    const requestIdForAttempt = clientRequestId;
    setValidationError(null);
    setSubmitError(null);
    setSuccessMessage(null);
    setUploading(true);
    setProgress(5);

    try {
      await onSubmit(files, requestIdForAttempt, (pct) => {
        setProgress(Math.max(0, Math.min(100, Math.round(pct))));
      });
      setProgress(100);
      setSuccessMessage(
        `Nộp thành công ${files.length} tệp (ClientRequestId: ${requestIdForAttempt.slice(0, 8)}…).`,
      );
      setFiles([]);
      // Sinh UUIDv4 moi cho lan nop tiep theo
      setClientRequestId(generateUuidV4());
      onSuccess?.(requestIdForAttempt);
    } catch (err) {
      // GIU NGUYEN clientRequestId de neu nguoi dung nhan thu lai -> server chong trung an toan
      setSubmitError(parseProblemDetail(err));
    } finally {
      setUploading(false);
    }
  };

  if (disabled) {
    return (
      <div className="rounded-xl border border-[var(--color-border)] bg-[var(--color-bg)] p-4 text-sm text-[var(--color-text-muted)]">
        {disabledMessage}
      </div>
    );
  }

  const buttonText = uploading
    ? `Đang tải lên ${progress}%`
    : submitLabel || (onDismiss ? 'Nộp lại' : 'Nộp bài');

  return (
    <div id="submit" className="space-y-3">
      <label
        htmlFor={inputId}
        onDragEnter={(e) => {
          e.preventDefault();
          if (!uploading) setDragActive(true);
        }}
        onDragOver={(e) => {
          e.preventDefault();
          if (!uploading) setDragActive(true);
        }}
        onDragLeave={(e) => {
          e.preventDefault();
          setDragActive(false);
        }}
        onDrop={(e) => {
          e.preventDefault();
          setDragActive(false);
          const dropped = Array.from(e.dataTransfer.files ?? []);
          if (dropped.length > 0) applyNextFiles(dropped, 'append');
        }}
        className={[
          'drop flex cursor-pointer flex-col items-center justify-center rounded-xl border-2 border-dashed px-4 py-6 text-center transition-colors',
          dragActive
            ? 'border-[var(--color-primary)] bg-[var(--color-primary-soft)]'
            : 'border-[var(--color-border-strong)] bg-[var(--color-bg)] hover:border-[var(--color-primary)] hover:bg-[var(--color-control-hover)]',
          uploading ? 'pointer-events-none opacity-60' : '',
        ]
          .filter(Boolean)
          .join(' ')}
      >
        <input
          id={inputId}
          ref={fileInputRef}
          className="sr-only"
          type="file"
          multiple
          disabled={uploading}
          accept={acceptAttr}
          onChange={(e) => {
            const picked = Array.from(e.target.files ?? []);
            if (picked.length > 0) applyNextFiles(picked, 'append');
            e.target.value = '';
          }}
        />
        <CloudUpload
          size={30}
          className="mb-2 text-[var(--color-primary)]"
          aria-hidden="true"
        />
        <strong className="text-sm font-semibold text-[var(--color-text)]">
          Kéo thả tệp vào đây
        </strong>
        <span className="mt-0.5 text-xs text-[var(--color-text-muted)]">
          hoặc <u className="font-medium text-[var(--color-primary)]">chọn tệp từ máy</u>
        </span>
      </label>

      <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-[var(--color-text-muted)]">
        <span>
          Định dạng:{' '}
          <strong className="font-medium text-[var(--color-text)]">
            {effectiveExtensions.map((e) => e.toUpperCase()).join(', ')}
          </strong>
        </span>
        <span className="font-mono-code">
          {files.length}/{maxFiles} tệp · {formatFileSize(totalBytes)}/
          {formatFileSize(maxTotalBytes)}
        </span>
      </div>

      {/* Thanh muc su dung dung luong 50 MiB */}
      {files.length > 0 && (
        <div
          className="h-1.5 w-full overflow-hidden rounded-full bg-slate-200"
          aria-label="Dung lượng đã chọn"
        >
          <div
            className={`h-full transition-all ${
              usagePercent > 90
                ? 'bg-[var(--color-warning)]'
                : 'bg-[var(--color-primary)]'
            }`}
            style={{ width: `${usagePercent}%` }}
          />
        </div>
      )}

      {/* Danh sach tep da chon */}
      {files.length > 0 && (
        <ul className="space-y-2" aria-label="Danh sách tệp chuẩn bị nộp">
          {files.map((file, idx) => (
            <li
              key={`${file.name}-${file.size}-${file.lastModified}-${idx}`}
              className="file flex items-center gap-2.5 rounded-lg border border-[var(--color-border)] bg-white px-3 py-2 text-sm"
            >
              <FileText
                size={16}
                className="shrink-0 text-[var(--color-primary)]"
                aria-hidden="true"
              />
              <span className="min-w-0 flex-1 break-all font-medium text-[var(--color-text)]">
                {file.name}
              </span>
              <small className="font-mono-code shrink-0 text-xs text-[var(--color-text-muted)]">
                {formatFileSize(file.size)}
              </small>
              <button
                type="button"
                disabled={uploading}
                aria-label={`Bỏ tệp ${file.name}`}
                onClick={() => removeFileAt(idx)}
                className="shrink-0 rounded-md p-1 text-slate-500 transition-colors hover:bg-red-50 hover:text-[var(--color-danger)] disabled:opacity-40"
              >
                <X size={16} aria-hidden="true" />
              </button>
            </li>
          ))}
        </ul>
      )}

      {/* Loi validate client-side */}
      {validationError && (
        <ErrorPanel
          compact
          error={{
            status: 400,
            code: 'CLIENT_VALIDATION_ERROR',
            title: 'Tệp chưa hợp lệ',
            detail: validationError,
            timestamp: new Date().toISOString(),
          }}
          onDismiss={() => setValidationError(null)}
        />
      )}

      {/* Loi tu server RFC 7807 */}
      {submitError && (
        <ErrorPanel
          compact
          error={submitError}
          onRetry={files.length > 0 ? () => void handleSubmit() : undefined}
          onDismiss={() => setSubmitError(null)}
        />
      )}

      {/* Thanh tien do upload */}
      {uploading && (
        <div className="space-y-1">
          <div className="flex items-center justify-between text-xs text-[var(--color-text-muted)]">
            <span>Đang truyền tệp qua mạng LAN…</span>
            <span className="font-mono-code font-medium text-[var(--color-primary)]">
              {progress}%
            </span>
          </div>
          <progress
            className="h-2 w-full overflow-hidden rounded-full accent-[var(--color-primary)]"
            value={progress}
            max={100}
            aria-label="Tiến độ tải lên bài nộp"
          />
        </div>
      )}

      {/* Thong bao thanh cong */}
      {successMessage && (
        <div
          role="status"
          className="flex items-center gap-2 rounded-lg border border-emerald-200 bg-[var(--color-success-soft)] px-3 py-2 text-xs font-medium text-[var(--color-success-text)]"
        >
          <CheckCircle2 size={16} className="shrink-0" aria-hidden="true" />
          <span>{successMessage}</span>
        </div>
      )}

      {onDismiss && (
        <div className="notice flex items-center gap-2 rounded-lg border border-[var(--color-border)] bg-[var(--color-primary-soft)] px-3 py-2 text-xs text-[var(--color-primary)]">
          <Info size={15} className="shrink-0" aria-hidden="true" />
          <span>
            Bài nộp mới sẽ tạo phiên bản tiếp theo (AttemptNo + 1) và không ghi
            đè các phiên bản trước.
          </span>
        </div>
      )}

      {/* Thanh chan: hien ClientRequestId + nut Hủy / Nộp bài */}
      <div className="actions flex flex-wrap items-center justify-between gap-2 pt-1">
        <span
          className="font-mono-code inline-flex items-center gap-1.5 text-[11px] text-[var(--color-text-muted)]"
          title={`Idempotency Key (ClientRequestId): ${clientRequestId}`}
        >
          <KeyRound size={12} aria-hidden="true" />
          ID: {clientRequestId.slice(0, 8)}…
        </span>

        <div className="flex items-center gap-2">
          {onDismiss && (
            <button
              type="button"
              disabled={uploading}
              onClick={onDismiss}
              className="cancel inline-flex h-10 items-center justify-center rounded-lg border border-[var(--color-border-strong)] bg-white px-4 text-sm font-medium text-[var(--color-text)] transition-colors hover:bg-[var(--color-control-hover)] disabled:opacity-50"
            >
              Hủy
            </button>
          )}
          <button
            type="button"
            disabled={files.length === 0 || uploading}
            onClick={() => void handleSubmit()}
            className="primary inline-flex h-10 items-center justify-center gap-2 rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white transition-colors hover:bg-[var(--color-primary-hover)] disabled:cursor-not-allowed disabled:opacity-50"
          >
            <Upload size={16} aria-hidden="true" />
            {buttonText}
          </button>
        </div>
      </div>
    </div>
  );
}

export default MultiFileDropzone;
