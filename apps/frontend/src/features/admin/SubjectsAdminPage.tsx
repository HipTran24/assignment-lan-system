import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { BookOpen, FolderKanban, RefreshCw, Search } from 'lucide-react';
import { parseProblemDetail, type ApiProblemDetail } from '../../api/problemDetail';
import { classApi, subjectApi } from '../../api/services';
import { ErrorPanel } from '../../components/logic/ErrorPanel';
import {
  DataTable,
  EmptyState,
  LoadingSkeleton,
  StatusBadge,
} from '../../components/ui-kit';
import AppShell from '../../layouts/AppShell';
import type { ClassSummaryDto, SubjectDto } from '../../mocks';
import { useAuth } from '../../stores/authStore';
import { useConnection } from '../LivePage';

export default function SubjectsAdminPage() {
  const { user } = useAuth();
  const connection = useConnection();

  const [subjects, setSubjects] = useState<SubjectDto[]>([]);
  const [classes, setClasses] = useState<ClassSummaryDto[]>([]);
  const [query, setQuery] = useState('');
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<ApiProblemDetail | null>(null);

  const load = useCallback(
    async (isRefresh = false) => {
      if (!user) return;
      if (isRefresh) setRefreshing(true);
      else setLoading(true);
      setError(null);
      try {
        const [subjectList, classList] = await Promise.all([
          subjectApi.list(),
          classApi.list(user).catch(() => []),
        ]);
        setSubjects(subjectList);
        setClasses(classList);
      } catch (err) {
        setError(parseProblemDetail(err));
      } finally {
        setLoading(false);
        setRefreshing(false);
      }
    },
    [user],
  );

  useEffect(() => {
    void load(false);
  }, [load]);

  if (!user) return null;

  const normalizedQuery = query.trim().toLowerCase();
  const filtered = subjects.filter((s) =>
    s.subjectName.toLowerCase().includes(normalizedQuery),
  );

  const countClassesForSubject = (subjectName: string) =>
    classes.filter((c) => c.subjectName === subjectName).length;

  return (
    <AppShell user={user} courses={classes} connection={connection}>
      <section className="mx-auto max-w-5xl space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h1 className="text-2xl font-semibold tracking-tight text-[var(--color-text)]">
              Danh mục môn học
            </h1>
            <p className="mt-1 text-sm text-[var(--color-text-muted)]">
              Danh sách môn học trong CSDL MySQL chuẩn hóa với bộ đối chiếu phân
              biệt dấu tiếng Việt (<code className="font-mono-code">utf8mb4_0900_as_ci</code>).
            </p>
          </div>
          <div className="flex items-center gap-2">
            <Link
              to="/classes"
              className="inline-flex h-10 items-center gap-1.5 rounded-lg border border-[var(--color-border-strong)] bg-white px-3.5 text-sm font-medium text-[var(--color-text)] hover:bg-[var(--color-control-hover)]"
            >
              <FolderKanban size={15} aria-hidden="true" />
              Xem các lớp học ({classes.length})
            </Link>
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
        </div>

        <div className="panel flex flex-wrap items-center justify-between gap-3">
          <label className="relative min-w-[240px] flex-1">
            <Search
              size={16}
              className="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-[var(--color-icon)]"
              aria-hidden="true"
            />
            <input
              type="search"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Tìm tên môn học (phân biệt dấu tiếng Việt)…"
              aria-label="Tìm kiếm môn học"
              className="h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white pr-3 pl-9 text-sm text-[var(--color-text)] outline-none focus:border-[var(--color-primary)]"
            />
          </label>
          <StatusBadge tone="blue">
            Tổng cộng: {subjects.length} môn học
          </StatusBadge>
        </div>

        {loading ? (
          <LoadingSkeleton />
        ) : error ? (
          <ErrorPanel error={error} onRetry={() => void load(false)} />
        ) : filtered.length === 0 ? (
          <div className="panel">
            <EmptyState>
              {query
                ? 'Không tìm thấy môn học nào khớp từ khóa.'
                : 'Chưa có môn học nào trong hệ thống.'}
            </EmptyState>
          </div>
        ) : (
          <section className="panel space-y-3">
            <DataTable
              columns={['Mã môn', 'Tên môn học', 'Số lớp đang gắn', 'Trạng thái']}
            >
              {filtered.map((subj) => {
                const classCount = countClassesForSubject(subj.subjectName);
                return (
                  <tr
                    key={subj.subjectId}
                    className="border-t border-[var(--color-border)]"
                  >
                    <td className="py-3 pr-4">
                      <code className="font-mono-code text-xs text-[var(--color-text-muted)]">
                        #{subj.subjectId}
                      </code>
                    </td>
                    <td className="py-3 pr-4">
                      <div className="flex items-center gap-2.5">
                        <BookOpen
                          size={16}
                          className="text-[var(--color-primary)]"
                          aria-hidden="true"
                        />
                        <strong className="text-sm font-medium text-[var(--color-text)]">
                          {subj.subjectName}
                        </strong>
                      </div>
                    </td>
                    <td className="py-3 pr-4">
                      <span className="font-mono-code text-xs font-medium">
                        {classCount} lớp
                      </span>
                    </td>
                    <td className="py-3 pr-4">
                      <StatusBadge tone={classCount > 0 ? 'green' : 'blue'}>
                        {classCount > 0 ? 'Đang sử dụng' : 'Danh mục sẵn có'}
                      </StatusBadge>
                    </td>
                  </tr>
                );
              })}
            </DataTable>
          </section>
        )}
      </section>
    </AppShell>
  );
}
