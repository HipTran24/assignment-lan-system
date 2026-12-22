import { useEffect, useId, useRef, type ReactNode } from 'react';
import { AlertTriangle, HelpCircle, X } from 'lucide-react';

export interface ConfirmDialogProps {
  open: boolean;
  title: string;
  description: string;
  details?: ReactNode;
  confirmLabel?: string;
  cancelLabel?: string;
  tone?: 'primary' | 'danger' | 'warning';
  loading?: boolean;
  onConfirm: () => void | Promise<void>;
  onCancel: () => void;
}

/**
 * Hop thoai xac nhan thao tac quan trong dung <dialog> chuan HTML5 (trap focus + Escape).
 * Vo hieu hoa nut bam khi dang xu ly (loading) de tranh gui trung lap.
 */
export function ConfirmDialog({
  open,
  title,
  description,
  details,
  confirmLabel = 'Xác nhận',
  cancelLabel = 'Hủy',
  tone = 'primary',
  loading = false,
  onConfirm,
  onCancel,
}: ConfirmDialogProps) {
  const dialogRef = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  const descId = useId();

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

  const confirmBtnClass =
    tone === 'danger'
      ? 'bg-[var(--color-danger)] hover:bg-red-800 text-white'
      : tone === 'warning'
        ? 'bg-[var(--color-warning)] hover:bg-amber-800 text-white'
        : 'bg-[var(--color-primary)] hover:bg-[var(--color-primary-hover)] text-white';

  const iconBgClass =
    tone === 'danger'
      ? 'bg-[var(--color-danger-soft)] text-[var(--color-danger)]'
      : tone === 'warning'
        ? 'bg-[var(--color-warning-soft)] text-[var(--color-warning)]'
        : 'bg-[var(--color-primary-soft)] text-[var(--color-primary)]';

  return (
    <dialog
      ref={dialogRef}
      aria-labelledby={titleId}
      aria-describedby={descId}
      onCancel={(e) => {
        e.preventDefault();
        if (!loading) onCancel();
      }}
      onClick={(e) => {
        if (e.target === e.currentTarget && !loading) {
          onCancel();
        }
      }}
      className="m-auto w-[min(460px,calc(100vw-2rem))] rounded-xl border border-[var(--color-border)] bg-[var(--color-surface)] p-0 text-[var(--color-text)] shadow-xl backdrop:bg-[var(--color-overlay)]"
    >
      <div className="p-5">
        <div className="flex items-start gap-3">
          <span
            className={`mt-0.5 inline-flex h-10 w-10 shrink-0 items-center justify-center rounded-xl ${iconBgClass}`}
            aria-hidden="true"
          >
            {tone === 'primary' ? (
              <HelpCircle size={20} />
            ) : (
              <AlertTriangle size={20} />
            )}
          </span>
          <div className="min-w-0 flex-1">
            <div className="flex items-start justify-between gap-2">
              <h2
                id={titleId}
                className="text-base font-semibold text-[var(--color-text)]"
              >
                {title}
              </h2>
              <button
                type="button"
                disabled={loading}
                onClick={onCancel}
                aria-label="Đóng hộp thoại xác nhận"
                className="rounded-lg p-1 text-slate-500 transition-colors hover:bg-slate-100 hover:text-slate-900 disabled:opacity-50"
              >
                <X size={18} aria-hidden="true" />
              </button>
            </div>
            <p
              id={descId}
              className="mt-1.5 text-sm leading-relaxed text-[var(--color-text-muted)]"
            >
              {description}
            </p>
            {details && (
              <div className="mt-3 rounded-lg border border-[var(--color-border)] bg-[var(--color-bg)] p-3 text-xs text-slate-700">
                {details}
              </div>
            )}
          </div>
        </div>

        <div className="mt-5 flex items-center justify-end gap-2.5 border-t border-[var(--color-border)] pt-4">
          <button
            type="button"
            disabled={loading}
            onClick={onCancel}
            className="inline-flex h-10 items-center justify-center rounded-lg border border-[var(--color-border-strong)] bg-white px-4 text-sm font-medium text-[var(--color-text)] transition-colors hover:bg-[var(--color-control-hover)] disabled:cursor-not-allowed disabled:opacity-50"
          >
            {cancelLabel}
          </button>
          <button
            type="button"
            disabled={loading}
            onClick={() => void onConfirm()}
            className={`inline-flex h-10 items-center justify-center rounded-lg px-4 text-sm font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-60 ${confirmBtnClass}`}
          >
            {loading ? 'Đang xử lý…' : confirmLabel}
          </button>
        </div>
      </div>
    </dialog>
  );
}

export default ConfirmDialog;
