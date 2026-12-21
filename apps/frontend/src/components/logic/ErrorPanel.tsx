import { AlertCircle, RefreshCw, X } from 'lucide-react';
import {
  parseProblemDetail,
  type ApiProblemDetail,
} from '../../api/problemDetail';

export interface ErrorPanelProps {
  error: ApiProblemDetail | unknown | null | undefined;
  title?: string;
  onRetry?: () => void;
  onDismiss?: () => void;
  compact?: boolean;
  className?: string;
}

function formatLockedUntil(iso: string): string {
  const parsed = Date.parse(iso);
  if (!Number.isFinite(parsed)) return iso;
  return new Date(parsed).toLocaleString('vi-VN', {
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    timeZone: 'Asia/Ho_Chi_Minh',
  });
}

/**
 * Hien thi loi chuan RFC 7807 ProblemDetail (status, code, title, detail, timestamp).
 * Dam bao WCAG AA, co role="alert" va tuy chon Thu lai / Dong.
 */
export function ErrorPanel({
  error,
  title,
  onRetry,
  onDismiss,
  compact = false,
  className = '',
}: ErrorPanelProps) {
  if (!error) return null;

  const problem = parseProblemDetail(error);
  const statusBadge =
    problem.status > 0
      ? `HTTP ${problem.status} · ${problem.code}`
      : problem.code;

  return (
    <div
      role="alert"
      aria-live="assertive"
      className={[
        'rounded-xl border border-red-200 bg-[var(--color-danger-soft)] text-left text-[var(--color-text)]',
        compact ? 'p-3' : 'p-4',
        className,
      ]
        .filter(Boolean)
        .join(' ')}
    >
      <div className="flex items-start gap-3">
        <AlertCircle
          size={compact ? 18 : 20}
          className="mt-0.5 shrink-0 text-[var(--color-danger)]"
          aria-hidden="true"
        />
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-2">
            <strong className="text-sm font-semibold text-[var(--color-danger)]">
              {title || problem.title}
            </strong>
            <span className="font-mono-code inline-flex items-center rounded-md border border-red-200 bg-white px-2 py-0.5 text-xs font-medium text-red-800">
              {statusBadge}
            </span>
          </div>

          <p className="mt-1 text-sm leading-relaxed text-slate-800">
            {problem.detail}
          </p>

          {problem.lockedUntil && (
            <p className="mt-1 text-xs font-medium text-red-800">
              Thời điểm mở khóa dự kiến:{' '}
              <span className="font-mono-code">
                {formatLockedUntil(problem.lockedUntil)}
              </span>
            </p>
          )}

          {!compact && problem.timestamp && (
            <p className="font-mono-code mt-1.5 text-[11px] text-slate-500">
              {problem.instance ? `${problem.instance} · ` : ''}
              {problem.timestamp}
            </p>
          )}

          {onRetry && (
            <div className="mt-3 flex flex-wrap gap-2">
              <button
                type="button"
                onClick={onRetry}
                className="inline-flex h-9 items-center gap-1.5 rounded-lg bg-[var(--color-primary)] px-3.5 text-xs font-medium text-white transition-colors hover:bg-[var(--color-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--color-focus)]"
              >
                <RefreshCw size={14} aria-hidden="true" />
                Thử lại
              </button>
            </div>
          )}
        </div>

        {onDismiss && (
          <button
            type="button"
            onClick={onDismiss}
            aria-label="Đóng thông báo lỗi"
            className="shrink-0 rounded-lg p-1 text-slate-500 transition-colors hover:bg-red-100 hover:text-red-800 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--color-focus)]"
          >
            <X size={16} aria-hidden="true" />
          </button>
        )}
      </div>
    </div>
  );
}

export default ErrorPanel;
