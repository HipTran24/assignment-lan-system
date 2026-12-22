import { useCallback, useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { ArrowRight, CheckCircle2, ClipboardList, ListChecks } from 'lucide-react';
import { parseProblemDetail, type ApiProblemDetail } from '../api/problemDetail';
import { assignmentApi, classApi, submissionApi } from '../api/services';
import { CountdownTimer } from '../components/logic/CountdownTimer';
import { ErrorPanel } from '../components/logic/ErrorPanel';
import {
  EmptyState,
  LoadingSkeleton,
  StatusBadge,
} from '../components/ui-kit';
import { useConnection } from '../features/LivePage';
import AppShell from '../layouts/AppShell';
import type {
  AssignmentDetailDto,
  ClassSummaryDto,
  SubmissionDto,
} from '../mocks';
import { useAuth } from '../stores/authStore';

export default function AssignmentsListRoute() {
  const { user } = useAuth();
  const connection = useConnection();
  const [searchParams, setSearchParams] = useSearchParams();
  const filterParam = searchParams.get('filter') ?? 'all';

  const [courses, setCourses] = useState<ClassSummaryDto[]>([]);
  const [items, setItems] = useState<AssignmentDetailDto[]>([]);
  const [mySubmissionsByAssignment, setMySubmissionsByAssignment] = useState<
    Map<number, SubmissionDto>
  >(new Map());
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<ApiProblemDetail | null>(null);

  const load = useCallback(async () => {
    if (!user) return;
    setLoading(true);
    setError(null);
    try {
      const [classList, mySubmissions] = await Promise.all([
        classApi.list(user),
        user.role === 'STUDENT'
          ? submissionApi.listMine().catch(() => [])
          : Promise.resolve([]),
      ]);
      const lists = await Promise.all(
        classList.map((c) => assignmentApi.listByClass(c.classId).catch(() => [])),
      );
      const flat = lists
        .flat()
        .filter((a) => user.role === 'TEACHER' || a.status === 'PUBLISHED')
        .sort((a, b) => Date.parse(a.dueAt) - Date.parse(b.dueAt));

      const subMap = new Map<number, SubmissionDto>();
      for (const s of mySubmissions) {
        if (typeof s.assignmentId === 'number') {
          const prev = subMap.get(s.assignmentId);
          if (!prev || s.attemptNo > prev.attemptNo) {
            subMap.set(s.assignmentId, s);
          }
        }
      }

      setCourses(classList);
      setItems(flat);
      setMySubmissionsByAssignment(subMap);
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

  const isStudent = user.role === 'STUDENT';
  const activeFilter =
    isStudent && (filterParam === 'done' || filterParam === 'pending')
      ? filterParam
      : 'all';

  const visibleItems = items.filter((a) => {
    if (!isStudent || activeFilter === 'all') return true;
    const hasSub = mySubmissionsByAssignment.has(a.assignmentId);
    return activeFilter === 'done' ? hasSub : !hasSub;
  });

  const submittedCount = items.filter((a) =>
    mySubmissionsByAssignment.has(a.assignmentId),
  ).length;

  return (
    <AppShell user={user} courses={courses} connection={connection}>
      <section className="mx-auto max-w-5xl space-y-5">
        <div className="flex flex-wrap items-end justify-between gap-3">
          <div>
            <h1 className="text-2xl font-semibold tracking-tight text-[var(--color-text)]">
              {isStudent && activeFilter === 'done'
                ? 'Lịch sử nộp bài'
                : 'Danh sách bài tập'}
            </h1>
            <p className="mt-1 text-sm text-[var(--color-text-muted)]">
              {isStudent && activeFilter === 'done'
                ? 'Các bài tập bạn đã nộp thành công trong mạng LAN kèm phiên bản mới nhất.'
                : 'Tổng hợp bài tập từ các lớp học của bạn kèm đồng hồ hạn nộp đồng bộ giờ server.'}
            </p>
          </div>

          {isStudent && items.length > 0 && (
            <div
              role="group"
              aria-label="Lọc bài tập theo trạng thái nộp"
              className="inline-flex rounded-lg border border-[var(--color-border)] bg-[var(--color-surface)] p-1 text-xs font-medium"
            >
              {[
                { id: 'all', label: `Tất cả (${items.length})` },
                { id: 'done', label: `Đã nộp (${submittedCount})` },
                {
                  id: 'pending',
                  label: `Chưa nộp (${items.length - submittedCount})`,
                },
              ].map((tab) => {
                const active = activeFilter === tab.id;
                return (
                  <button
                    key={tab.id}
                    type="button"
                    aria-pressed={active}
                    onClick={() => {
                      if (tab.id === 'all') {
                        setSearchParams({}, { replace: true });
                      } else {
                        setSearchParams({ filter: tab.id }, { replace: true });
                      }
                    }}
                    className={
                      'rounded-md px-3 py-1.5 transition-colors ' +
                      (active
                        ? 'bg-[var(--color-primary)] text-white'
                        : 'text-[var(--color-text-muted)] hover:text-[var(--color-text)]')
                    }
                  >
                    {tab.label}
                  </button>
                );
              })}
            </div>
          )}
        </div>

        {loading ? (
          <LoadingSkeleton />
        ) : error ? (
          <ErrorPanel error={error} onRetry={() => void load()} />
        ) : visibleItems.length === 0 ? (
          <div className="panel">
            <EmptyState>
              {isStudent && activeFilter === 'done'
                ? 'Bạn chưa có bài tập nào đã nộp.'
                : isStudent && activeFilter === 'pending'
                  ? 'Bạn đã hoàn thành toàn bộ bài tập được giao.'
                  : 'Chưa có bài tập nào được giao.'}
            </EmptyState>
          </div>
        ) : (
          <div className="space-y-3">
            {visibleItems.map((a) => {
              const latestSub = mySubmissionsByAssignment.get(a.assignmentId);
              const publishedGrade =
                latestSub?.grade?.status === 'PUBLISHED' ? latestSub.grade : null;
              return (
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
                      {a.status === 'DRAFT' && (
                        <StatusBadge tone="blue">Bản nháp</StatusBadge>
                      )}
                      {a.isLocked && <StatusBadge tone="red">Đã khóa</StatusBadge>}
                      {isStudent && latestSub && (
                        <StatusBadge tone={latestSub.isLate ? 'amber' : 'green'}>
                          <span className="inline-flex items-center gap-1">
                            <CheckCircle2 size={12} aria-hidden="true" />
                            Đã nộp · Lần #{latestSub.attemptNo}
                          </span>
                        </StatusBadge>
                      )}
                      {isStudent && publishedGrade && (
                        <StatusBadge tone="blue">
                          Điểm: {publishedGrade.score.toLocaleString('vi-VN')}/10
                        </StatusBadge>
                      )}
                    </div>
                    <p className="mt-1 text-xs text-[var(--color-text-muted)]">
                      {a.className ? `${a.className} · ` : ''}Định dạng:{' '}
                      <span className="font-mono-code">
                        {a.allowedExtensions.join(', ')}
                      </span>
                    </p>
                  </div>

                  <div className="flex flex-wrap items-center gap-2.5">
                    <CountdownTimer
                      dueAt={a.dueAt}
                      lateUntil={a.lateUntil}
                      isLocked={a.isLocked}
                      variant="inline"
                      showSyncMeta={false}
                    />
                    {user.role === 'TEACHER' && a.status !== 'DRAFT' && (
                      <Link
                        to={`/assignments/${a.assignmentId}/submissions`}
                        className="inline-flex h-9 items-center gap-1.5 rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-xs font-medium text-[var(--color-text)] hover:bg-[var(--color-control-hover)]"
                      >
                        <ListChecks size={14} aria-hidden="true" />
                        Quản lý bài nộp
                      </Link>
                    )}
                    <Link
                      to={`/assignments/${a.assignmentId}`}
                      className="inline-flex h-9 items-center gap-1.5 rounded-lg bg-[var(--color-primary)] px-3.5 text-xs font-medium text-white hover:bg-[var(--color-primary-hover)]"
                    >
                      Mở bài tập
                      <ArrowRight size={14} aria-hidden="true" />
                    </Link>
                  </div>
                </article>
              );
            })}
          </div>
        )}
      </section>
    </AppShell>
  );
}
