import {
  useEffect,
  useId,
  useRef,
  useState,
  type FormEvent,
} from 'react';
import {
  FileText,
  Lock,
  Paperclip,
  Send,
  Trash2,
  Unlock,
  Upload,
  X,
} from 'lucide-react';
import {
  createProblemDetail,
  parseProblemDetail,
  type ApiProblemDetail,
} from '../../api/problemDetail';
import { assignmentApi } from '../../api/services';
import { ConfirmDialog } from '../../components/logic/ConfirmDialog';
import { ErrorPanel } from '../../components/logic/ErrorPanel';
import {
  DEFAULT_ALLOWED_EXTENSIONS,
  DEFAULT_MAX_TOTAL_BYTES,
  formatFileSize,
} from '../../components/logic/fileValidation';
import { StatusBadge } from '../../components/ui-kit';
import type {
  AssignmentDetailDto,
  AssignmentFileDto,
  UserDto,
} from '../../mocks';

export interface AssignmentFormModalProps {
  open: boolean;
  mode: 'create' | 'edit';
  classId: number;
  user: UserDto;
  initialAssignment?: AssignmentDetailDto | null;
  onClose: () => void;
  onSaved: (saved: AssignmentDetailDto) => void;
}

function toDatetimeLocalValue(iso: string | null | undefined): string {
  if (!iso) return '';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '';
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function defaultTomorrowDueLocal(): string {
  const d = new Date(Date.now() + 24 * 60 * 60 * 1000);
  d.setHours(23, 59, 0, 0);
  return toDatetimeLocalValue(d.toISOString());
}

/**
 * Modal Tao / Sua bai tap cho Giang vien (GD 2):
 * - Tieu de, mo ta, han nop (dueAt), han nop muon (lateUntil > dueAt)
 * - Chon duoi tep cho phep (allowedExtensions, de trong = whitelist chung server)
 * - Dinh kem tep de (POST /assignments/{id}/files) & xoa tep cu (DELETE .../files/{fileId})
 * - Tuy chon cong bo ngay / nut Cong bo / Khoa & Mo khoa nhan bai
 * - Khoa nut gui khi dang luu hoac dang upload tep de, hien loi RFC 7807 qua ErrorPanel
 */
export function AssignmentFormModal({
  open,
  mode,
  classId,
  user,
  initialAssignment,
  onClose,
  onSaved,
}: AssignmentFormModalProps) {
  const dialogRef = useRef<HTMLDialogElement>(null);
  const fileInputRef = useRef<HTMLInputElement>(null);
  const titleId = useId();

  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');
  const [dueAtLocal, setDueAtLocal] = useState('');
  const [lateUntilLocal, setLateUntilLocal] = useState('');
  const [selectedExts, setSelectedExts] = useState<string[]>([]);
  const [publishImmediately, setPublishImmediately] = useState(false);

  const [existingFiles, setExistingFiles] = useState<AssignmentFileDto[]>([]);
  const [queuedFiles, setQueuedFiles] = useState<File[]>([]);
  const [status, setStatus] = useState<AssignmentDetailDto['status']>('DRAFT');
  const [isLocked, setIsLocked] = useState(false);

  const [busy, setBusy] = useState(false);
  const [uploadProgress, setUploadProgress] = useState<number | null>(null);
  const [error, setError] = useState<ApiProblemDetail | null>(null);

  const [deleteFileTarget, setDeleteFileTarget] =
    useState<AssignmentFileDto | null>(null);
  const [deleteFileBusy, setDeleteFileBusy] = useState(false);

  const [lifecycleConfirm, setLifecycleConfirm] = useState<
    'publish' | 'lock' | 'unlock' | null
  >(null);
  const [lifecycleBusy, setLifecycleBusy] = useState(false);

  useEffect(() => {
    if (!open) return;
    setError(null);
    setQueuedFiles([]);
    setUploadProgress(null);

    if (mode === 'edit' && initialAssignment) {
      setTitle(initialAssignment.title);
      setDescription(initialAssignment.description);
      setDueAtLocal(toDatetimeLocalValue(initialAssignment.dueAt));
      setLateUntilLocal(toDatetimeLocalValue(initialAssignment.lateUntil));
      setSelectedExts([...initialAssignment.allowedExtensions]);
      setExistingFiles([...initialAssignment.files]);
      setStatus(initialAssignment.status);
      setIsLocked(initialAssignment.isLocked);
      setPublishImmediately(false);
    } else {
      setTitle('');
      setDescription('');
      setDueAtLocal(defaultTomorrowDueLocal());
      setLateUntilLocal('');
      setSelectedExts(['pdf', 'zip', 'docx']);
      setExistingFiles([]);
      setStatus('DRAFT');
      setIsLocked(false);
      setPublishImmediately(false);
    }
  }, [open, mode, initialAssignment]);

  useEffect(() => {
    const dialog = dialogRef.current;
    if (!dialog) return;
    if (open && !dialog.open) {
      dialog.showModal();
    } else if (!open && dialog.open) {
      dialog.close();
    }
  }, [open]);

  if (!open) return null;

  const toggleExt = (ext: string) => {
    setSelectedExts((prev) =>
      prev.includes(ext) ? prev.filter((e) => e !== ext) : [...prev, ext],
    );
  };

  const handleQueueFiles = (incoming: File[]) => {
    if (busy || incoming.length === 0) return;
    const next = [...queuedFiles, ...incoming];
    const empty = next.find((f) => f.size <= 0);
    if (empty) {
      setError(
        createProblemDetail(
          400,
          'EMPTY_FILE',
          `Không chấp nhận tệp đề rỗng (0 byte): ${empty.name}.`,
        ),
      );
      return;
    }
    const totalBytes = next.reduce((sum, f) => sum + f.size, 0);
    if (totalBytes > DEFAULT_MAX_TOTAL_BYTES) {
      setError(
        createProblemDetail(
          413,
          'PAYLOAD_TOO_LARGE',
          `Tổng dung lượng tệp đề mới (${formatFileSize(totalBytes)}) vượt quá giới hạn 50 MiB.`,
        ),
      );
      return;
    }
    setError(null);
    setQueuedFiles(next);
  };

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    if (busy) return;

    const cleanTitle = title.trim();
    const cleanDesc = description.trim();
    if (!cleanTitle || !cleanDesc) {
      setError(
        createProblemDetail(
          400,
          'VALIDATION_ERROR',
          'Vui lòng nhập đầy đủ tiêu đề và yêu cầu chi tiết của bài tập.',
        ),
      );
      return;
    }

    const dueMs = Date.parse(dueAtLocal);
    if (!dueAtLocal || !Number.isFinite(dueMs)) {
      setError(
        createProblemDetail(400, 'VALIDATION_ERROR', 'Hạn nộp bài không hợp lệ.'),
      );
      return;
    }

    let lateIso: string | null = null;
    if (lateUntilLocal.trim()) {
      const lateMs = Date.parse(lateUntilLocal);
      if (!Number.isFinite(lateMs) || lateMs <= dueMs) {
        setError(
          createProblemDetail(
            400,
            'INVALID_LATE_UNTIL',
            'Hạn nộp muộn (LateUntil) phải sau hạn nộp chính (DueAt).',
          ),
        );
        return;
      }
      lateIso = new Date(lateMs).toISOString();
    }

    if (mode === 'create' && publishImmediately && dueMs <= Date.now()) {
      setError(
        createProblemDetail(
          400,
          'DUE_AT_MUST_BE_FUTURE',
          'Để công bố ngay, hạn nộp bài (DueAt) phải nằm ở tương lai.',
        ),
      );
      return;
    }

    setBusy(true);
    setError(null);
    setUploadProgress(null);

    const payload = {
      title: cleanTitle,
      description: cleanDesc,
      dueAt: new Date(dueMs).toISOString(),
      lateUntil: lateIso,
      allowedExtensions: selectedExts,
    };

    try {
      let saved: AssignmentDetailDto;
      if (mode === 'edit' && initialAssignment) {
        saved = await assignmentApi.update(
          user,
          initialAssignment.assignmentId,
          payload,
        );
      } else {
        saved = await assignmentApi.create(user, classId, payload);
      }

      if (queuedFiles.length > 0) {
        setUploadProgress(5);
        const uploaded = await assignmentApi.uploadFiles(
          saved.assignmentId,
          queuedFiles,
          (pct) => setUploadProgress(pct),
        );
        saved = { ...saved, files: [...saved.files, ...uploaded] };
      }

      if (mode === 'create' && publishImmediately) {
        saved = await assignmentApi.publish(user, saved.assignmentId);
      }

      onSaved(saved);
      onClose();
    } catch (err) {
      setError(parseProblemDetail(err));
    } finally {
      setBusy(false);
      setUploadProgress(null);
    }
  };

  const handleConfirmDeleteFile = async () => {
    if (!deleteFileTarget || !initialAssignment) return;
    setDeleteFileBusy(true);
    setError(null);
    try {
      await assignmentApi.deleteFile(
        initialAssignment.assignmentId,
        deleteFileTarget.fileId,
      );
      const nextFiles = existingFiles.filter(
        (f) => f.fileId !== deleteFileTarget.fileId,
      );
      setExistingFiles(nextFiles);
      onSaved({ ...initialAssignment, files: nextFiles });
      setDeleteFileTarget(null);
    } catch (err) {
      setError(parseProblemDetail(err));
      setDeleteFileTarget(null);
    } finally {
      setDeleteFileBusy(false);
    }
  };

  const handleConfirmLifecycle = async () => {
    if (!lifecycleConfirm || !initialAssignment) return;
    setLifecycleBusy(true);
    setError(null);
    try {
      let updated: AssignmentDetailDto;
      if (lifecycleConfirm === 'publish') {
        updated = await assignmentApi.publish(user, initialAssignment.assignmentId);
      } else {
        updated = await assignmentApi.lock(
          user,
          initialAssignment.assignmentId,
          lifecycleConfirm === 'lock',
        );
      }
      setStatus(updated.status);
      setIsLocked(updated.isLocked);
      onSaved(updated);
      setLifecycleConfirm(null);
    } catch (err) {
      setError(parseProblemDetail(err));
      setLifecycleConfirm(null);
    } finally {
      setLifecycleBusy(false);
    }
  };

  const isEdit = mode === 'edit' && Boolean(initialAssignment);

  return (
    <>
      <dialog
        ref={dialogRef}
        aria-labelledby={titleId}
        onCancel={(e) => {
          e.preventDefault();
          if (!busy) onClose();
        }}
        onClick={(e) => {
          if (e.target === e.currentTarget && !busy) onClose();
        }}
        className="m-auto max-h-[90vh] w-[min(680px,calc(100vw-2rem))] overflow-y-auto rounded-xl border border-[var(--color-border)] bg-[var(--color-surface)] p-0 text-[var(--color-text)] shadow-xl backdrop:bg-[var(--color-overlay)]"
      >
        <form onSubmit={(e) => void handleSubmit(e)} className="p-5" noValidate>
          <div className="flex items-start justify-between gap-3 border-b border-[var(--color-border)] pb-3">
            <div>
              <h2 id={titleId} className="text-base font-semibold">
                {isEdit ? 'Chỉnh sửa bài tập' : 'Tạo bài tập mới'}
              </h2>
              <p className="mt-0.5 text-xs text-[var(--color-text-muted)]">
                Thiết lập đề bài, hạn nộp, định dạng tệp cho phép và đính kèm tệp
                đề.
              </p>
            </div>
            <button
              type="button"
              disabled={busy}
              onClick={onClose}
              aria-label="Đóng cửa sổ bài tập"
              className="rounded-lg p-1 text-slate-500 hover:bg-slate-100 disabled:opacity-40"
            >
              <X size={18} aria-hidden="true" />
            </button>
          </div>

          {/* Thanh trang thai & tac vu nhanh khi sua bai tap */}
          {isEdit && status !== 'ARCHIVED' && (
            <div className="mt-4 flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[var(--color-border)] bg-[var(--color-bg)] px-3.5 py-2.5">
              <div className="flex flex-wrap items-center gap-2">
                <StatusBadge
                  tone={
                    status === 'PUBLISHED'
                      ? isLocked
                        ? 'red'
                        : 'green'
                      : 'blue'
                  }
                >
                  {status === 'DRAFT'
                    ? 'Bản nháp'
                    : isLocked
                      ? 'Đã khóa nhận bài'
                      : 'Đã công bố'}
                </StatusBadge>
                <span className="text-xs text-[var(--color-text-muted)]">
                  Mã bài tập:{' '}
                  <code className="font-mono-code font-medium">
                    #{initialAssignment?.assignmentId}
                  </code>
                </span>
              </div>

              <div className="flex flex-wrap items-center gap-2">
                {status === 'DRAFT' && (
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => setLifecycleConfirm('publish')}
                    className="inline-flex h-8 items-center gap-1.5 rounded-lg bg-[var(--color-primary)] px-3 text-xs font-medium text-white hover:bg-[var(--color-primary-hover)] disabled:opacity-50"
                  >
                    <Send size={13} aria-hidden="true" />
                    Công bố
                  </button>
                )}
                {status === 'PUBLISHED' && (
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() =>
                      setLifecycleConfirm(isLocked ? 'unlock' : 'lock')
                    }
                    className="inline-flex h-8 items-center gap-1.5 rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-xs font-medium text-[var(--color-text)] hover:bg-[var(--color-control-hover)] disabled:opacity-50"
                  >
                    {isLocked ? (
                      <>
                        <Unlock size={13} aria-hidden="true" />
                        Mở khóa nhận bài
                      </>
                    ) : (
                      <>
                        <Lock size={13} aria-hidden="true" />
                        Khóa nhận bài
                      </>
                    )}
                  </button>
                )}
              </div>
            </div>
          )}

          {error && (
            <div className="mt-4">
              <ErrorPanel
                compact
                error={error}
                onDismiss={() => setError(null)}
              />
            </div>
          )}

          <div className="mt-4 space-y-4">
            <div>
              <label
                htmlFor="assignment-title"
                className="mb-1 block text-sm font-medium"
              >
                Tiêu đề bài tập{' '}
                <span className="text-[var(--color-danger)]">*</span>
              </label>
              <input
                id="assignment-title"
                type="text"
                required
                maxLength={200}
                disabled={busy}
                value={title}
                onChange={(e) => setTitle(e.target.value)}
                placeholder="Ví dụ: Bài thực hành 05 — Truyền tệp HTTP/1.1 Range & ETag"
                className="h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-sm outline-none focus:border-[var(--color-primary)]"
              />
            </div>

            <div>
              <label
                htmlFor="assignment-desc"
                className="mb-1 block text-sm font-medium"
              >
                Yêu cầu chi tiết{' '}
                <span className="text-[var(--color-danger)]">*</span>
              </label>
              <textarea
                id="assignment-desc"
                required
                rows={4}
                disabled={busy}
                value={description}
                onChange={(e) => setDescription(e.target.value)}
                placeholder="Mô tả yêu cầu bài làm, cấu trúc tệp nộp, tiêu chí chấm điểm…"
                className="w-full rounded-lg border border-[var(--color-border-strong)] bg-white p-3 text-sm outline-none focus:border-[var(--color-primary)]"
              />
            </div>

            {/* Han nop & han muon */}
            <div className="grid gap-3 sm:grid-cols-2">
              <div>
                <label
                  htmlFor="assignment-due"
                  className="mb-1 block text-sm font-medium"
                >
                  Hạn nộp đúng hạn (DueAt){' '}
                  <span className="text-[var(--color-danger)]">*</span>
                </label>
                <input
                  id="assignment-due"
                  type="datetime-local"
                  required
                  disabled={busy}
                  value={dueAtLocal}
                  onChange={(e) => setDueAtLocal(e.target.value)}
                  className="h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-sm outline-none focus:border-[var(--color-primary)]"
                />
              </div>

              <div>
                <label
                  htmlFor="assignment-late"
                  className="mb-1 block text-sm font-medium"
                >
                  Hạn cuối nộp muộn (LateUntil)
                </label>
                <input
                  id="assignment-late"
                  type="datetime-local"
                  disabled={busy}
                  value={lateUntilLocal}
                  onChange={(e) => setLateUntilLocal(e.target.value)}
                  className="h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-sm outline-none focus:border-[var(--color-primary)]"
                />
                <p className="mt-1 text-[11px] text-[var(--color-text-muted)]">
                  Để trống nếu không cho phép nộp muộn.
                </p>
              </div>
            </div>

            {/* Chon duoi tep cho phep */}
            <div>
              <div className="mb-1.5 flex flex-wrap items-center justify-between gap-2">
                <span className="text-sm font-medium">
                  Định dạng tệp sinh viên được phép nộp
                </span>
                <div className="flex items-center gap-2 text-xs">
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => setSelectedExts(['pdf', 'docx', 'zip'])}
                    className="font-medium text-[var(--color-primary)] hover:underline"
                  >
                    Bộ cơ bản (PDF, DOCX, ZIP)
                  </button>
                  <span className="text-slate-300">|</span>
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => setSelectedExts([])}
                    className="font-medium text-[var(--color-text-muted)] hover:underline"
                  >
                    Mặc định server (18 đuôi)
                  </button>
                </div>
              </div>

              <div className="flex flex-wrap gap-1.5 rounded-lg border border-[var(--color-border)] bg-[var(--color-bg)] p-2.5">
                {DEFAULT_ALLOWED_EXTENSIONS.map((ext) => {
                  const active = selectedExts.includes(ext);
                  return (
                    <button
                      key={ext}
                      type="button"
                      disabled={busy}
                      aria-pressed={active}
                      onClick={() => toggleExt(ext)}
                      className={`font-mono-code rounded-md border px-2 py-1 text-xs font-medium transition-colors ${
                        active
                          ? 'border-[var(--color-primary)] bg-[var(--color-primary)] text-white'
                          : 'border-[var(--color-border-strong)] bg-white text-[var(--color-text-muted)] hover:border-[var(--color-primary)] hover:text-[var(--color-primary)]'
                      }`}
                    >
                      .{ext}
                    </button>
                  );
                })}
              </div>
              <p className="mt-1 text-[11px] text-[var(--color-text-muted)]">
                {selectedExts.length === 0
                  ? 'Đang bỏ trống: áp dụng toàn bộ 18 định dạng chuẩn của máy chủ.'
                  : `Đã chọn ${selectedExts.length} định dạng: ${selectedExts.join(', ')}.`}
              </p>
            </div>

            {/* Tep de dinh kem */}
            <div>
              <div className="mb-1.5 flex items-center justify-between gap-2">
                <span className="inline-flex items-center gap-1.5 text-sm font-medium">
                  <Paperclip size={15} aria-hidden="true" />
                  Tệp đề bài đính kèm
                </span>
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => fileInputRef.current?.click()}
                  className="inline-flex h-8 items-center gap-1.5 rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-xs font-medium text-[var(--color-primary)] hover:bg-[var(--color-control-hover)] disabled:opacity-50"
                >
                  <Upload size={13} aria-hidden="true" />
                  Chọn tệp đề
                </button>
                <input
                  ref={fileInputRef}
                  type="file"
                  multiple
                  disabled={busy}
                  className="sr-only"
                  onChange={(e) => {
                    const picked = Array.from(e.target.files ?? []);
                    handleQueueFiles(picked);
                    e.target.value = '';
                  }}
                />
              </div>

              {existingFiles.length === 0 && queuedFiles.length === 0 ? (
                <p className="rounded-lg border border-dashed border-[var(--color-border-strong)] bg-[var(--color-bg)] px-3 py-3 text-center text-xs text-[var(--color-text-muted)]">
                  Chưa có tệp đề nào. Bạn có thể đính kèm PDF, Word, mã nguồn mẫu
                  (tối đa 50 MiB).
                </p>
              ) : (
                <ul className="space-y-2">
                  {existingFiles.map((f) => (
                    <li
                      key={f.fileId}
                      className="flex items-center gap-2.5 rounded-lg border border-[var(--color-border)] bg-white px-3 py-2 text-xs"
                    >
                      <FileText
                        size={15}
                        className="shrink-0 text-[var(--color-primary)]"
                        aria-hidden="true"
                      />
                      <div className="min-w-0 flex-1">
                        <p className="truncate font-medium text-[var(--color-text)]">
                          {f.originalName}
                        </p>
                        <p className="font-mono-code text-[11px] text-[var(--color-text-muted)]">
                          {formatFileSize(f.sizeBytes)} · SHA-256:{' '}
                          {f.sha256.slice(0, 12)}…
                        </p>
                      </div>
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => setDeleteFileTarget(f)}
                        aria-label={`Xóa tệp đề ${f.originalName}`}
                        className="rounded-md p-1.5 text-slate-500 hover:bg-red-50 hover:text-[var(--color-danger)] disabled:opacity-40"
                      >
                        <Trash2 size={14} aria-hidden="true" />
                      </button>
                    </li>
                  ))}
                  {queuedFiles.map((f, idx) => (
                    <li
                      key={`${f.name}-${f.size}-${idx}`}
                      className="flex items-center gap-2.5 rounded-lg border border-blue-200 bg-[var(--color-primary-soft)] px-3 py-2 text-xs"
                    >
                      <FileText
                        size={15}
                        className="shrink-0 text-[var(--color-primary)]"
                        aria-hidden="true"
                      />
                      <span className="min-w-0 flex-1 truncate font-medium text-[var(--color-text)]">
                        {f.name}{' '}
                        <span className="font-normal text-[var(--color-primary)]">
                          (sẽ tải lên khi lưu)
                        </span>
                      </span>
                      <span className="font-mono-code text-[11px] text-[var(--color-text-muted)]">
                        {formatFileSize(f.size)}
                      </span>
                      <button
                        type="button"
                        disabled={busy}
                        aria-label={`Bỏ tệp ${f.name}`}
                        onClick={() =>
                          setQueuedFiles((prev) => prev.filter((_, i) => i !== idx))
                        }
                        className="rounded-md p-1 text-slate-500 hover:bg-white hover:text-[var(--color-danger)]"
                      >
                        <X size={14} aria-hidden="true" />
                      </button>
                    </li>
                  ))}
                </ul>
              )}

              {uploadProgress !== null && (
                <div className="mt-2 space-y-1">
                  <div className="flex justify-between text-xs text-[var(--color-text-muted)]">
                    <span>Đang tải tệp đề lên máy chủ LAN…</span>
                    <span className="font-mono-code font-medium">
                      {uploadProgress}%
                    </span>
                  </div>
                  <progress
                    value={uploadProgress}
                    max={100}
                    className="h-2 w-full accent-[var(--color-primary)]"
                  />
                </div>
              )}
            </div>

            {mode === 'create' && (
              <label className="flex cursor-pointer items-center gap-2.5 rounded-lg border border-[var(--color-border)] bg-[var(--color-bg)] px-3 py-2.5 text-sm">
                <input
                  type="checkbox"
                  disabled={busy}
                  checked={publishImmediately}
                  onChange={(e) => setPublishImmediately(e.target.checked)}
                  className="h-4 w-4 accent-[var(--color-primary)]"
                />
                <span>
                  <strong className="font-medium text-[var(--color-text)]">
                    Công bố bài tập ngay sau khi tạo
                  </strong>
                  <span className="block text-xs text-[var(--color-text-muted)]">
                    Sinh viên trong lớp sẽ thấy đề bài và đồng hồ đếm ngược ngay lập
                    tức.
                  </span>
                </span>
              </label>
            )}
          </div>

          <div className="mt-5 flex items-center justify-end gap-2 border-t border-[var(--color-border)] pt-4">
            <button
              type="button"
              disabled={busy}
              onClick={onClose}
              className="inline-flex h-10 items-center rounded-lg border border-[var(--color-border-strong)] bg-white px-4 text-sm font-medium hover:bg-[var(--color-control-hover)] disabled:opacity-50"
            >
              Hủy
            </button>
            <button
              type="submit"
              disabled={busy || !title.trim() || !description.trim()}
              className="inline-flex h-10 items-center rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white hover:bg-[var(--color-primary-hover)] disabled:cursor-not-allowed disabled:opacity-50"
            >
              {busy
                ? uploadProgress !== null
                  ? `Đang tải tệp ${uploadProgress}%…`
                  : 'Đang lưu…'
                : isEdit
                  ? 'Lưu thay đổi'
                  : publishImmediately
                    ? 'Tạo & Công bố'
                    : 'Lưu bản nháp'}
            </button>
          </div>
        </form>
      </dialog>

      <ConfirmDialog
        open={deleteFileTarget !== null}
        title="Xóa tệp đề bài?"
        description={`Tệp "${deleteFileTarget?.originalName ?? ''}" sẽ bị gỡ khỏi bài tập này.`}
        confirmLabel="Xóa tệp"
        tone="danger"
        loading={deleteFileBusy}
        onConfirm={handleConfirmDeleteFile}
        onCancel={() => setDeleteFileTarget(null)}
      />

      <ConfirmDialog
        open={lifecycleConfirm !== null}
        title={
          lifecycleConfirm === 'publish'
            ? 'Công bố bài tập này?'
            : lifecycleConfirm === 'lock'
              ? 'Khóa nhận bài thủ công?'
              : 'Mở khóa nhận bài?'
        }
        description={
          lifecycleConfirm === 'publish'
            ? 'Sau khi công bố, toàn bộ sinh viên ACTIVE trong lớp sẽ xem được đề bài và nộp bài.'
            : lifecycleConfirm === 'lock'
              ? 'Sinh viên sẽ tạm thời không thể nộp hoặc nộp lại bài tập cho đến khi bạn mở khóa.'
              : 'Sinh viên trong thời hạn sẽ có thể tiếp tục nộp bài tập.'
        }
        confirmLabel={
          lifecycleConfirm === 'publish'
            ? 'Công bố'
            : lifecycleConfirm === 'lock'
              ? 'Khóa nhận bài'
              : 'Mở khóa'
        }
        tone={lifecycleConfirm === 'lock' ? 'warning' : 'primary'}
        loading={lifecycleBusy}
        onConfirm={handleConfirmLifecycle}
        onCancel={() => setLifecycleConfirm(null)}
      />
    </>
  );
}

export default AssignmentFormModal;
