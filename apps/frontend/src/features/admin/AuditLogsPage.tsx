import { useCallback, useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  ChevronLeft,
  ChevronRight,
  LogOut,
  RefreshCw,
  RotateCcw,
  ScrollText,
  X,
} from 'lucide-react';
import {
  createProblemDetail,
  parseProblemDetail,
  type ApiProblemDetail,
} from '../../api/problemDetail';
import { auditApi } from '../../api/services';
import { ConfirmDialog } from '../../components/logic/ConfirmDialog';
import { ErrorPanel } from '../../components/logic/ErrorPanel';
import Dropdown from '../../components/ui-kit/Dropdown';
import {
  DataTable,
  EmptyState,
  LoadingSkeleton,
  StatusBadge,
} from '../../components/ui-kit';
import AppShell from '../../layouts/AppShell';
import type { AuditLogDto } from '../../mocks';
import { useAuth } from '../../stores/authStore';
import { useConnection } from '../LivePage';

const PAGE_SIZE = 15;

const ROLE_LABELS: Record<string, string> = {
  ADMIN: 'Quản trị viên',
  TEACHER: 'Giảng viên',
  STUDENT: 'Sinh viên',
};

function formatActorUsername(log: AuditLogDto): string {
  if (log.actorUsername && log.actorUsername.trim()) {
    return log.actorUsername.trim();
  }
  if (log.actorId != null) {
    return `#${log.actorId}`;
  }
  return '—';
}

function formatTargetRole(log: AuditLogDto): string {
  const rawRole = log.targetRole ?? log.actorRole;
  if (rawRole && ROLE_LABELS[rawRole]) {
    return ROLE_LABELS[rawRole];
  }
  if (rawRole && rawRole.trim()) {
    return rawRole.trim();
  }
  return '—';
}

const ACTION_META: Record<
  string,
  { label: string; tone: 'green' | 'amber' | 'red' | 'blue' }
> = {
  LOGIN_OK: { label: 'Đăng nhập thành công', tone: 'blue' },
  LOGIN_FAIL: { label: 'Đăng nhập thất bại', tone: 'amber' },
  CREATE_USER: { label: 'Tạo tài khoản', tone: 'green' },
  IMPORT_STUDENTS: { label: 'Nhập danh sách sinh viên', tone: 'green' },
  LOCK_USER: { label: 'Khóa tài khoản', tone: 'red' },
  UNLOCK_USER: { label: 'Mở khóa tài khoản', tone: 'green' },
  RESET_PASSWORD: { label: 'Đặt lại mật khẩu', tone: 'amber' },
  LOGOUT: { label: 'Đăng xuất', tone: 'blue' },
  ACCESS_DENIED: { label: 'Truy cập bị từ chối', tone: 'red' },
  SUBMIT: { label: 'Nộp bài tập', tone: 'green' },
  DOWNLOAD: { label: 'Tải tệp', tone: 'blue' },
  GRADE_PUBLISHED: { label: 'Công bố điểm', tone: 'green' },
  JOIN_CLASS: { label: 'Tham gia lớp', tone: 'green' },
  REMOVE_MEMBER: { label: 'Loại thành viên', tone: 'amber' },
  CREATE_CLASS: { label: 'Tạo lớp học', tone: 'blue' },
  ARCHIVE_CLASS: { label: 'Lưu trữ lớp', tone: 'amber' },
  CREATE_ASSIGNMENT: { label: 'Tạo bài tập', tone: 'blue' },
  PUBLISH_ASSIGNMENT: { label: 'Công bố bài tập', tone: 'green' },
  LOCK_ASSIGNMENT: { label: 'Khóa bài tập', tone: 'amber' },
  UNLOCK_ASSIGNMENT: { label: 'Mở khóa bài tập', tone: 'blue' },
};

const ACTION_OPTIONS: Record<string, string> = {
  '': 'Tất cả hành động',
  SUBMIT: 'Nộp bài tập',
  DOWNLOAD: 'Tải tệp',
  GRADE_PUBLISHED: 'Công bố điểm',
  LOGIN_OK: 'Đăng nhập thành công',
  LOGIN_FAIL: 'Đăng nhập thất bại',
  CREATE_USER: 'Tạo tài khoản',
  IMPORT_STUDENTS: 'Nhập danh sách sinh viên',
  LOCK_USER: 'Khóa tài khoản',
  UNLOCK_USER: 'Mở khóa tài khoản',
  RESET_PASSWORD: 'Đặt lại mật khẩu',
  ACCESS_DENIED: 'Truy cập bị từ chối',
  JOIN_CLASS: 'Tham gia lớp',
  REMOVE_MEMBER: 'Loại thành viên',
  CREATE_CLASS: 'Tạo lớp học',
  PUBLISH_ASSIGNMENT: 'Công bố bài tập',
  LOCK_ASSIGNMENT: 'Khóa bài tập',
};

function formatDateTime(iso: string): { date: string; time: string } {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) {
    return { date: iso, time: '' };
  }
  return {
    date: d.toLocaleDateString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' }),
    time: d.toLocaleTimeString('vi-VN', {
      hour12: false,
      timeZone: 'Asia/Ho_Chi_Minh',
    }),
  };
}

function getActionBadge(action: string): {
  label: string;
  tone: 'green' | 'amber' | 'red' | 'blue';
} {
  return ACTION_META[action] ?? { label: action, tone: 'blue' };
}

function LogDetailDrawer({
  log,
  onClose,
}: {
  log: AuditLogDto;
  onClose: () => void;
}) {
  const ref = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (!dialog.open) dialog.showModal();
    return () => {
      if (dialog.open) dialog.close();
    };
  }, []);

  const badge = getActionBadge(log.action);
  const formatted = formatDateTime(log.createdAt);

  return (
    <dialog
      ref={ref}
      className="history"
      aria-labelledby="audit-detail-title"
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      onClick={(e) => {
        if (
          e.target === e.currentTarget &&
          e.clientX < e.currentTarget.getBoundingClientRect().left
        ) {
          onClose();
        }
      }}
    >
      <header>
        <h2 id="audit-detail-title">Chi tiết nhật ký #{log.logId}</h2>
        <button
          type="button"
          aria-label="Đóng chi tiết nhật ký"
          onClick={onClose}
        >
          <X size={20} aria-hidden="true" />
        </button>
      </header>

      <div className="mt-3 space-y-4">
        <div className="flex flex-wrap items-center gap-2">
          <StatusBadge tone={badge.tone}>{badge.label}</StatusBadge>
          <span className="font-mono-code text-xs text-[var(--color-text-muted)]">
            {formatted.date} · {formatted.time}
          </span>
        </div>

        <section className="rounded-xl border border-[var(--color-border)] bg-[var(--color-bg)] p-4">
          <h3 className="mt-0 text-xs font-semibold uppercase tracking-wider text-[var(--color-text-muted)]">
            Thông tin truy vết
          </h3>
          <dl className="mt-3 divide-y divide-[var(--color-border)] text-sm">
            {[
              ['Mã bản ghi', `#${log.logId}`],
              ['Hành động', badge.label],
              ['Người thực hiện', formatActorUsername(log)],
              ['Đối tượng', formatTargetRole(log)],
              ...(log.targetUsername &&
              log.targetUsername !== log.actorUsername
                ? [['Tài khoản tác động', log.targetUsername]]
                : []),
              ['Địa chỉ IP', log.ipAddress ?? '—'],
              ['Thời điểm', `${formatted.date} · ${formatted.time}`],
            ].map(([label, value]) => (
              <div
                key={label}
                className="flex items-center justify-between gap-3 py-2"
              >
                <dt className="text-xs text-[var(--color-text-muted)]">
                  {label}
                </dt>
                <dd className="font-mono-code text-right text-xs font-medium text-[var(--color-text)] break-all">
                  {value}
                </dd>
              </div>
            ))}
          </dl>
        </section>

        <section className="rounded-xl border border-[var(--color-border)] bg-white p-4">
          <h3 className="mt-0 text-xs font-semibold uppercase tracking-wider text-[var(--color-text-muted)]">
            Mô tả sự kiện
          </h3>
          <p className="mt-2 text-sm leading-relaxed text-[var(--color-text)]">
            {log.description || 'Không có mô tả bổ sung.'}
          </p>
        </section>

        <div className="flex justify-end pt-2">
          <button
            type="button"
            onClick={onClose}
            className="inline-flex h-10 items-center rounded-lg border border-[var(--color-border-strong)] bg-white px-4 text-sm font-medium text-[var(--color-text)] hover:bg-[var(--color-control-hover)]"
          >
            Đóng
          </button>
        </div>
      </div>
    </dialog>
  );
}

/**
 * Trang nhat ky he thong /admin/logs (chi ADMIN):
 * - Ap chuan docs/UI_GUIDE.md (AppShell, DataTable, Dropdown, StatusBadge, LoadingSkeleton, EmptyState)
 * - Loc theo tu ngay, den ngay, hanh dong + phan trang server-side + ngan xem chi tiet
 */
export default function AuditLogsPage() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const connection = useConnection();

  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');
  const [actionFilter, setActionFilter] = useState('');
  const [page, setPage] = useState(0);

  const [rows, setRows] = useState<AuditLogDto[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [totalPages, setTotalPages] = useState(1);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<ApiProblemDetail | null>(null);
  const [selectedLog, setSelectedLog] = useState<AuditLogDto | null>(null);

  const [logoutOpen, setLogoutOpen] = useState(false);
  const [logoutBusy, setLogoutBusy] = useState(false);

  const invalidDateRange = Boolean(fromDate && toDate && fromDate > toDate);

  const loadLogs = useCallback(
    async (isRefresh = false) => {
      if (!user || invalidDateRange) return;
      if (isRefresh) setRefreshing(true);
      else setLoading(true);
      setError(null);
      try {
        const res = await auditApi.listLogs(user, {
          page,
          size: PAGE_SIZE,
          action: actionFilter || undefined,
          from: fromDate || undefined,
          to: toDate || undefined,
        });
        setRows(res.content);
        setTotalElements(res.totalElements);
        setTotalPages(Math.max(1, res.totalPages));
      } catch (err) {
        setError(parseProblemDetail(err));
      } finally {
        setLoading(false);
        setRefreshing(false);
      }
    },
    [user, page, actionFilter, fromDate, toDate, invalidDateRange],
  );

  useEffect(() => {
    void loadLogs(false);
  }, [loadLogs]);

  if (!user) return null;

  const hasFilters = Boolean(fromDate || toDate || actionFilter);
  const startIndex = totalElements === 0 ? 0 : page * PAGE_SIZE + 1;
  const endIndex = Math.min(totalElements, (page + 1) * PAGE_SIZE);

  return (
    <AppShell user={user} courses={[]} connection={connection}>
      <section className="mx-auto max-w-6xl space-y-5">
        {/* Header */}
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h1 className="text-2xl font-semibold tracking-tight text-[var(--color-text)]">
              Nhật ký hệ thống
            </h1>
          </div>
          <div className="flex items-center gap-2">
            <button
              type="button"
              disabled={loading || refreshing || invalidDateRange}
              onClick={() => void loadLogs(true)}
              className="inline-flex h-10 items-center gap-1.5 rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white transition-colors hover:bg-[var(--color-primary-hover)] disabled:opacity-50"
            >
              <RefreshCw
                size={15}
                className={refreshing ? 'animate-spin' : ''}
                aria-hidden="true"
              />
              {refreshing ? 'Đang tải…' : 'Làm mới'}
            </button>
            <button
              type="button"
              onClick={() => setLogoutOpen(true)}
              className="inline-flex h-10 items-center gap-1.5 rounded-lg border border-[var(--color-border-strong)] bg-white px-3.5 text-sm font-medium text-[var(--color-text)] hover:bg-[var(--color-control-hover)]"
            >
              <LogOut size={15} aria-hidden="true" />
              Đăng xuất
            </button>
          </div>
        </div>

        {/* Bo loc ngay & hanh dong */}
        <div className="panel flex flex-wrap items-end gap-3">
          <label className="flex min-w-[160px] flex-col gap-1 text-xs font-medium text-[var(--color-text-muted)]">
            Từ ngày
            <input
              type="date"
              max={toDate || undefined}
              value={fromDate}
              onChange={(e) => {
                setFromDate(e.target.value);
                setPage(0);
              }}
              className="h-10 rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-sm text-[var(--color-text)] outline-none focus:border-[var(--color-primary)]"
            />
          </label>

          <label className="flex min-w-[160px] flex-col gap-1 text-xs font-medium text-[var(--color-text-muted)]">
            Đến ngày
            <input
              type="date"
              min={fromDate || undefined}
              value={toDate}
              onChange={(e) => {
                setToDate(e.target.value);
                setPage(0);
              }}
              className="h-10 rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-sm text-[var(--color-text)] outline-none focus:border-[var(--color-primary)]"
            />
          </label>

          <div className="min-w-[240px] flex-1">
            <span className="mb-1 block text-xs font-medium text-[var(--color-text-muted)]">
              Hành động
            </span>
            <Dropdown
              label="Lọc theo hành động"
              value={actionFilter}
              options={ACTION_OPTIONS}
              onChange={(val) => {
                setActionFilter(val);
                setPage(0);
              }}
            />
          </div>

          {hasFilters && (
            <button
              type="button"
              onClick={() => {
                setFromDate('');
                setToDate('');
                setActionFilter('');
                setPage(0);
              }}
              className="inline-flex h-10 items-center gap-1.5 rounded-lg border border-[var(--color-border-strong)] bg-white px-3.5 text-sm font-medium text-[var(--color-text)] hover:bg-[var(--color-control-hover)]"
            >
              <RotateCcw size={14} aria-hidden="true" />
              Xóa lọc
            </button>
          )}
        </div>

        {/* Loi khoang ngay hoac loi API */}
        {invalidDateRange ? (
          <ErrorPanel
            compact
            error={createProblemDetail(
              400,
              'INVALID_DATE_RANGE',
              'Ngày bắt đầu phải trước hoặc trùng ngày kết thúc.',
            )}
          />
        ) : loading ? (
          <div className="space-y-3">
            <LoadingSkeleton />
            <LoadingSkeleton />
          </div>
        ) : error ? (
          <ErrorPanel error={error} onRetry={() => void loadLogs(false)} />
        ) : rows.length === 0 ? (
          <div className="panel">
            <EmptyState>
              {hasFilters
                ? 'Không có bản ghi nhật ký nào khớp với bộ lọc hiện tại.'
                : 'Chưa có bản ghi nhật ký hoạt động nào.'}
            </EmptyState>
          </div>
        ) : (
          <section className="panel space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2 text-sm font-medium text-[var(--color-text)]">
                <ScrollText
                  size={17}
                  className="text-[var(--color-primary)]"
                  aria-hidden="true"
                />
                <span>
                  Hiển thị{' '}
                  <strong className="font-mono-code">
                    {startIndex}–{endIndex}
                  </strong>{' '}
                  / <strong className="font-mono-code">{totalElements}</strong>{' '}
                  hoạt động
                </span>
              </div>
              <span className="font-mono-code text-xs text-[var(--color-text-muted)]">
                Trang {page + 1} / {totalPages}
              </span>
            </div>

            <DataTable
              columns={[
                'Thời gian',
                'Người thực hiện',
                'Hành động',
                'Đối tượng',
                'Địa chỉ IP',
                'Mô tả',
                '',
              ]}
            >
              {rows.map((log) => {
                const dt = formatDateTime(log.createdAt);
                const badge = getActionBadge(log.action);
                return (
                  <tr
                    key={log.logId}
                    onClick={() => setSelectedLog(log)}
                    className="cursor-pointer border-t border-[var(--color-border)] transition-colors hover:bg-[var(--color-bg)]"
                  >
                    <td className="py-3 pr-4">
                      <span className="font-mono-code block text-xs font-medium text-[var(--color-text)]">
                        {dt.date}
                      </span>
                      <small className="font-mono-code">{dt.time}</small>
                    </td>
                    <td className="py-3 pr-4">
                      <code className="font-mono-code text-xs font-medium text-[var(--color-text)]">
                        {formatActorUsername(log)}
                      </code>
                    </td>
                    <td className="py-3 pr-4">
                      <StatusBadge tone={badge.tone}>{badge.label}</StatusBadge>
                    </td>
                    <td className="py-3 pr-4">
                      <span className="text-xs font-medium text-[var(--color-text)]">
                        {formatTargetRole(log)}
                      </span>
                    </td>
                    <td className="py-3 pr-4">
                      <code className="font-mono-code text-xs text-[var(--color-text)]">
                        {log.ipAddress ?? '—'}
                      </code>
                    </td>
                    <td className="max-w-[260px] truncate py-3 pr-4 text-xs text-[var(--color-text-muted)]">
                      {log.description ?? '—'}
                    </td>
                    <td className="py-3 text-right">
                      <button
                        type="button"
                        aria-label={`Xem chi tiết nhật ký #${log.logId}`}
                        onClick={(e) => {
                          e.stopPropagation();
                          setSelectedLog(log);
                        }}
                        className="rounded-lg p-1.5 text-slate-500 hover:bg-[var(--color-control-hover)] hover:text-[var(--color-primary)]"
                      >
                        <ChevronRight size={16} aria-hidden="true" />
                      </button>
                    </td>
                  </tr>
                );
              })}
            </DataTable>

            {/* Phan trang */}
            <div className="flex items-center justify-between border-t border-[var(--color-border)] pt-3">
              <button
                type="button"
                disabled={page <= 0 || loading}
                onClick={() => setPage((p) => Math.max(0, p - 1))}
                className="inline-flex h-9 items-center gap-1 rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-xs font-medium text-[var(--color-text)] hover:bg-[var(--color-control-hover)] disabled:opacity-45"
              >
                <ChevronLeft size={15} aria-hidden="true" />
                Trang trước
              </button>
              <span className="font-mono-code text-xs text-[var(--color-text-muted)]">
                Trang {page + 1} / {totalPages}
              </span>
              <button
                type="button"
                disabled={page + 1 >= totalPages || loading}
                onClick={() => setPage((p) => p + 1)}
                className="inline-flex h-9 items-center gap-1 rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-xs font-medium text-[var(--color-text)] hover:bg-[var(--color-control-hover)] disabled:opacity-45"
              >
                Trang sau
                <ChevronRight size={15} aria-hidden="true" />
              </button>
            </div>
          </section>
        )}
      </section>

      {selectedLog && (
        <LogDetailDrawer
          log={selectedLog}
          onClose={() => setSelectedLog(null)}
        />
      )}

      <ConfirmDialog
        open={logoutOpen}
        title="Đăng xuất khỏi tài khoản Quản trị?"
        description="Phiên làm việc hiện tại sẽ được đóng."
        confirmLabel="Đăng xuất"
        loading={logoutBusy}
        onConfirm={async () => {
          setLogoutBusy(true);
          try {
            await logout();
            navigate('/login', { replace: true });
          } finally {
            setLogoutBusy(false);
            setLogoutOpen(false);
          }
        }}
        onCancel={() => setLogoutOpen(false)}
      />
    </AppShell>
  );
}
