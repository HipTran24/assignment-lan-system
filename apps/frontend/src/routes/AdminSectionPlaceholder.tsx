import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  BookOpen,
  ChevronLeft,
  ChevronRight,
  GraduationCap,
  Lock,
  RefreshCw,
  Search,
  Users,
} from 'lucide-react';
import { parseProblemDetail, type ApiProblemDetail } from '../api/problemDetail';
import { adminUserApi, type AdminUserSummaryDto } from '../api/services';
import { ErrorPanel } from '../components/logic/ErrorPanel';
import Dropdown from '../components/ui-kit/Dropdown';
import {
  DataTable,
  EmptyState,
  LoadingSkeleton,
  StatusBadge,
} from '../components/ui-kit';
import { useConnection } from '../features/LivePage';
import AppShell from '../layouts/AppShell';
import type { Role } from '../mocks';
import { useAuth } from '../stores/authStore';

const PAGE_SIZE = 15;

const ROLE_LABELS: Record<Role, string> = {
  ADMIN: 'Quản trị viên',
  TEACHER: 'Giảng viên',
  STUDENT: 'Sinh viên',
};

const ROLE_OPTIONS: Record<string, string> = {
  '': 'Tất cả vai trò',
  STUDENT: 'Sinh viên',
  TEACHER: 'Giảng viên',
  ADMIN: 'Quản trị viên',
};

function normalizeVi(input: string): string {
  return input
    .toLowerCase()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replaceAll('đ', 'd')
    .trim();
}

export default function AdminSectionPlaceholder({
  title,
}: {
  title: string;
  description?: string;
}) {
  const { user } = useAuth();
  const connection = useConnection();

  const [accounts, setAccounts] = useState<AdminUserSummaryDto[]>([]);
  const [query, setQuery] = useState('');
  const [roleFilter, setRoleFilter] = useState('');
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<ApiProblemDetail | null>(null);

  const load = useCallback(async (isRefresh = false) => {
    if (isRefresh) setRefreshing(true);
    else setLoading(true);
    setError(null);
    try {
      const list = await adminUserApi.list();
      setAccounts(list);
    } catch (err) {
      setError(parseProblemDetail(err));
    } finally {
      setLoading(false);
      setRefreshing(false);
    }
  }, []);

  useEffect(() => {
    void load(false);
  }, [load]);

  const filtered = useMemo(() => {
    const q = normalizeVi(query);
    return accounts.filter((u) => {
      if (roleFilter && u.role !== roleFilter) return false;
      if (!q) return true;
      const hay = normalizeVi(
        `${u.fullName} ${u.username} ${u.studentCode ?? ''} ${u.email ?? ''}`,
      );
      return hay.includes(q);
    });
  }, [accounts, query, roleFilter]);

  if (!user) return null;

  const totalPages = Math.max(1, Math.ceil(filtered.length / PAGE_SIZE));
  const safePage = Math.min(page, totalPages - 1);
  const start = safePage * PAGE_SIZE;
  const pageRows = filtered.slice(start, start + PAGE_SIZE);

  const teacherCount = accounts.filter((a) => a.role === 'TEACHER').length;
  const studentCount = accounts.filter((a) => a.role === 'STUDENT').length;
  const lockedCount = accounts.filter((a) => a.locked).length;

  return (
    <AppShell user={user} courses={[]} connection={connection}>
      <section className="mx-auto max-w-6xl space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h1 className="text-2xl font-semibold tracking-tight text-[var(--color-text)]">
              {title}
            </h1>
          </div>
          <button
            type="button"
            disabled={loading || refreshing}
            onClick={() => void load(true)}
            className="inline-flex h-10 items-center gap-1.5 rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white hover:bg-[var(--color-primary-hover)] disabled:opacity-50"
          >
            <RefreshCw
              size={15}
              className={refreshing ? 'animate-spin' : ''}
              aria-hidden="true"
            />
            {refreshing ? 'Đang tải…' : 'Làm mới'}
          </button>
        </div>

        <div className="grid gap-4 sm:grid-cols-4">
          {[
            ['Tổng tài khoản', accounts.length, Users],
            ['Giảng viên', teacherCount, BookOpen],
            ['Sinh viên', studentCount, GraduationCap],
            ['Tạm khóa', lockedCount, Lock],
          ].map(([label, count, Icon]) => {
            const CardIcon = Icon as typeof Users;
            return (
              <article
                key={String(label)}
                className="rounded-xl border border-[var(--color-border)] bg-[var(--color-surface)] p-4"
              >
                <div className="flex items-center gap-2 text-xs font-medium text-[var(--color-text-muted)]">
                  <CardIcon
                    size={15}
                    className="text-[var(--color-primary)]"
                    aria-hidden="true"
                  />
                  {String(label)}
                </div>
                <p className="font-mono-code mt-2 text-xl font-semibold text-[var(--color-text)]">
                  {Number(count)}
                </p>
              </article>
            );
          })}
        </div>

        <div className="panel flex flex-wrap items-center gap-3">
          <label className="relative min-w-[240px] flex-1">
            <Search
              size={16}
              className="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-[var(--color-icon)]"
              aria-hidden="true"
            />
            <input
              type="search"
              value={query}
              onChange={(e) => {
                setQuery(e.target.value);
                setPage(0);
              }}
              placeholder="Tìm theo họ tên hoặc mã số sinh viên…"
              aria-label="Tìm kiếm tài khoản"
              className="h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white pr-3 pl-9 text-sm text-[var(--color-text)] outline-none focus:border-[var(--color-primary)]"
            />
          </label>
          <div className="min-w-[200px]">
            <Dropdown
              label="Lọc theo vai trò"
              value={roleFilter}
              options={ROLE_OPTIONS}
              onChange={(val) => {
                setRoleFilter(val);
                setPage(0);
              }}
            />
          </div>
        </div>

        {loading ? (
          <LoadingSkeleton />
        ) : error ? (
          <ErrorPanel error={error} onRetry={() => void load(false)} />
        ) : filtered.length === 0 ? (
          <div className="panel">
            <EmptyState>Không tìm thấy tài khoản nào phù hợp.</EmptyState>
          </div>
        ) : (
          <section className="panel space-y-4">
            <DataTable
              columns={[
                'Họ và tên',
                'Tên đăng nhập',
                'Mã sinh viên',
                'Vai trò',
                'Trạng thái',
              ]}
            >
              {pageRows.map((acc) => (
                <tr
                  key={acc.userId}
                  className="border-t border-[var(--color-border)]"
                >
                  <td className="py-3 pr-4">
                    <strong className="text-sm font-medium text-[var(--color-text)]">
                      {acc.fullName}
                    </strong>
                    {acc.email && (
                      <small className="block text-xs text-[var(--color-text-muted)]">
                        {acc.email}
                      </small>
                    )}
                  </td>
                  <td className="py-3 pr-4">
                    <code className="font-mono-code text-xs text-[var(--color-text)]">
                      {acc.username}
                    </code>
                  </td>
                  <td className="py-3 pr-4">
                    <code className="font-mono-code text-xs text-[var(--color-text-muted)]">
                      {acc.studentCode ?? '—'}
                    </code>
                  </td>
                  <td className="py-3 pr-4 text-xs font-medium text-[var(--color-text)]">
                    {ROLE_LABELS[acc.role] ?? acc.role}
                  </td>
                  <td className="py-3 pr-4">
                    <StatusBadge tone={acc.locked ? 'red' : 'green'}>
                      {acc.locked ? 'Tạm khóa' : 'Hoạt động'}
                    </StatusBadge>
                  </td>
                </tr>
              ))}
            </DataTable>

            <div className="flex items-center justify-between border-t border-[var(--color-border)] pt-3">
              <button
                type="button"
                disabled={safePage <= 0}
                onClick={() => setPage((p) => Math.max(0, p - 1))}
                className="inline-flex h-9 items-center gap-1 rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-xs font-medium text-[var(--color-text)] hover:bg-[var(--color-control-hover)] disabled:opacity-45"
              >
                <ChevronLeft size={15} aria-hidden="true" />
                Trang trước
              </button>
              <span className="font-mono-code text-xs text-[var(--color-text-muted)]">
                Hiển thị {start + 1}–{Math.min(filtered.length, start + PAGE_SIZE)} /{' '}
                {filtered.length} tài khoản
              </span>
              <button
                type="button"
                disabled={safePage + 1 >= totalPages}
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
    </AppShell>
  );
}
