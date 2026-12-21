import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { ArrowRight, ClipboardList } from 'lucide-react';
import { parseProblemDetail, type ApiProblemDetail } from '../api/problemDetail';
import { assignmentApi, classApi } from '../api/services';
import { CountdownTimer } from '../components/logic/CountdownTimer';
import { ErrorPanel } from '../components/logic/ErrorPanel';
import {
  EmptyState,
  LoadingSkeleton,
  StatusBadge,
} from '../components/ui-kit';
import { useConnection } from '../features/LivePage';
import AppShell from '../layouts/AppShell';
import type { AssignmentDetailDto, ClassSummaryDto } from '../mocks';
import { useAuth } from '../stores/authStore';

export default function AssignmentsListRoute() {
  const { user } = useAuth();
  const connection = useConnection();
  const [courses, setCourses] = useState<ClassSummaryDto[]>([]);
  const [items, setItems] = useState<AssignmentDetailDto[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<ApiProblemDetail | null>(null);

  const load = useCallback(async () => {
    if (!user) return;
    setLoading(true);
    setError(null);
    try {
      const classList = await classApi.list(user);
      const lists = await Promise.all(
        classList.map((c) => assignmentApi.listByClass(c.classId).catch(() => [])),
      );
      const flat = lists
        .flat()
        .filter((a) => user.role === 'TEACHER' || a.status === 'PUBLISHED')
        .sort((a, b) => Date.parse(a.dueAt) - Date.parse(b.dueAt));
      setCourses(classList);
      setItems(flat);
    } catch (err) {
      setError(parseProblemDetail(err));
    } finally {
      setLoading(false);
    }
  }, [user]);

  useEffect(() => {
    void load();
  }, [load]);

  if (!user) return null;

  return (
    <AppShell user={user} courses={courses} connection={connection}>
      <section className="mx-auto max-w-5xl space-y-5">
        <div>
          <h1 className="text-2xl font-semibold tracking-tight text-[var(--color-text)]">
            Danh sách bài tập
          </h1>
          <p className="mt-1 text-sm text-[var(--color-text-muted)]">
            Tổng hợp bài tập từ các lớp học của bạn kèm đồng hồ hạn nộp đồng bộ giờ
            server.
          </p>
        </div>

        {loading ? (
          <LoadingSkeleton />
        ) : error ? (
          <ErrorPanel error={error} onRetry={() => void load()} />
        ) : items.length === 0 ? (
          <div className="panel">
            <EmptyState>Chưa có bài tập nào được giao.</EmptyState>
          </div>
        ) : (
          <div className="space-y-3">
            {items.map((a) => (
              <article
                key={a.assignmentId}
                className="flex flex-wrap items-center justify-between gap-4 rounded-xl border border-[var(--color-border)] bg-[var(--color-surface)] p-4 transition-colors hover:border-[var(--color-primary)]"
              >
                <div className="min-w-0 flex-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <ClipboardList
                      size={16}
                      className="text-[var(--color-primary)]"
                      aria-hidden="true"
                    />
                    <Link
                      to={`/assignments/${a.assignmentId}`}
                      className="text-base font-semibold text-[var(--color-text)] hover:text-[var(--color-primary)] hover:underline"
                    >
                      {a.title}
                    </Link>
                    {a.isLocked && <StatusBadge tone="red">Đã khóa</StatusBadge>}
                  </div>
                  <p className="mt-1 text-xs text-[var(--color-text-muted)]">
                    {a.className} · Định dạng:{' '}
                    <span className="font-mono-code">
                      {a.allowedExtensions.join(', ')}
                    </span>
                  </p>
                </div>

                <div className="flex flex-wrap items-center gap-3">
                  <CountdownTimer
                    dueAt={a.dueAt}
                    lateUntil={a.lateUntil}
                    isLocked={a.isLocked}
                    variant="inline"
                    showSyncMeta={false}
                  />
                  <Link
                    to={`/assignments/${a.assignmentId}`}
                    className="inline-flex h-9 items-center gap-1.5 rounded-lg bg-[var(--color-primary)] px-3.5 text-xs font-medium text-white hover:bg-[var(--color-primary-hover)]"
                  >
                    Mở bài tập
                    <ArrowRight size={14} aria-hidden="true" />
                  </Link>
                </div>
              </article>
            ))}
          </div>
        )}
      </section>
    </AppShell>
  );
}
