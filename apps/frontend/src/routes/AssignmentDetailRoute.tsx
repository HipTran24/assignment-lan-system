import { useCallback, useEffect, useState } from 'react';
import { useParams } from 'react-router-dom';
import { parseProblemDetail, type ApiProblemDetail } from '../api/problemDetail';
import { assignmentApi, classApi, submissionApi } from '../api/services';
import {
  CountdownTimer,
  type CountdownPhase,
} from '../components/logic/CountdownTimer';
import { ErrorPanel } from '../components/logic/ErrorPanel';
import { MultiFileDropzone } from '../components/logic/MultiFileDropzone';
import { LoadingSkeleton } from '../components/ui-kit';
import AssignmentDetail from '../features/assignments/AssignmentDetail';
import { useConnection } from '../features/LivePage';
import AppShell from '../layouts/AppShell';
import type {
  AssignmentDetailDto,
  ClassSummaryDto,
  SubmissionDto,
} from '../mocks';
import { useAuth } from '../stores/authStore';

/**
 * Trang chi tiet bai tap /assignments/:assignmentId ghep:
 * - Giao dien AssignmentDetail cua Tien
 * - CountdownTimer (dong bo gio server RTT/2) cua Bao
 * - MultiFileDropzone (1..5 tep, <= 50 MiB, UUIDv4 ClientRequestId) cua Bao
 * Hoat dong thong suot o ca che do Mock (GD 1) va Live API (GD 2).
 */
export default function AssignmentDetailRoute() {
  const { assignmentId } = useParams();
  const { user } = useAuth();
  const connection = useConnection();

  const numericId = Number(assignmentId);
  const [courses, setCourses] = useState<ClassSummaryDto[]>([]);
  const [course, setCourse] = useState<ClassSummaryDto | undefined>(undefined);
  const [assignment, setAssignment] = useState<AssignmentDetailDto | null>(null);
  const [submissions, setSubmissions] = useState<SubmissionDto[]>([]);
  const [phase, setPhase] = useState<CountdownPhase>('open');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<ApiProblemDetail | null>(null);

  const load = useCallback(async () => {
    if (!user) return;
    if (!Number.isSafeInteger(numericId) || numericId <= 0) {
      setError({
        status: 404,
        code: 'INVALID_ASSIGNMENT_ID',
        title: 'Đường dẫn bài tập không hợp lệ',
        detail: 'Mã bài tập phải là số nguyên dương.',
        timestamp: new Date().toISOString(),
      });
      setLoading(false);
      return;
    }

    setLoading(true);
    setError(null);
    try {
      const [detail, classList] = await Promise.all([
        assignmentApi.getDetail(numericId),
        classApi.list(user),
      ]);

      const foundCourse = classList.find((c) => c.classId === detail.classId);
      let items: SubmissionDto[] = [];
      if (user.role === 'STUDENT') {
        items = await submissionApi.listByAssignment(numericId);
        // Loc chi giu diem PUBLISHED phia client de dong nhat voi RBAC
        items = items
          .map((s) => ({
            ...s,
            grade: s.grade?.status === 'PUBLISHED' ? s.grade : null,
          }))
          .sort((a, b) => b.attemptNo - a.attemptNo);
      }

      setCourses(classList);
      setCourse(foundCourse);
      setAssignment(detail);
      setSubmissions(items);
    } catch (err) {
      setError(parseProblemDetail(err));
    } finally {
      setLoading(false);
    }
  }, [user, numericId]);

  useEffect(() => {
    void load();
  }, [load]);

  if (!user) return null;

  if (loading) {
    return (
      <AppShell user={user} courses={courses} connection={connection}>
        <LoadingSkeleton />
      </AppShell>
    );
  }

  if (error || !assignment) {
    return (
      <AppShell user={user} courses={courses} connection={connection}>
        <ErrorPanel error={error} onRetry={() => void load()} />
      </AppShell>
    );
  }

  const closed =
    assignment.isLocked ||
    assignment.status !== 'PUBLISHED' ||
    course?.status === 'ARCHIVED' ||
    phase === 'closed';

  const late = phase === 'late';

  return (
    <AppShell
      user={user}
      courses={courses}
      current={assignment}
      connection={connection}
    >
      <AssignmentDetail
        assignment={assignment}
        student={user.role === 'STUDENT'}
        course={course}
        items={submissions}
        backToClass={course ? `/classes/${course.classId}` : '/classes'}
        closed={closed}
        late={late}
        countdown={
          <CountdownTimer
            dueAt={assignment.dueAt}
            lateUntil={assignment.lateUntil}
            isLocked={assignment.isLocked}
            onPhaseChange={setPhase}
          />
        }
        renderUpload={(onDismiss) => (
          <MultiFileDropzone
            allowedExtensions={assignment.allowedExtensions}
            disabled={closed}
            disabledMessage={
              assignment.isLocked
                ? 'Bài tập đã bị giảng viên khóa nhận bài.'
                : 'Bài tập đã hết hạn nộp hoặc lớp đã lưu trữ.'
            }
            onDismiss={onDismiss}
            onSubmit={async (files, clientRequestId, onProgress) => {
              const created = await submissionApi.submit(
                assignment.assignmentId,
                files,
                clientRequestId,
                onProgress,
              );
              setSubmissions((prev) => {
                const exists = prev.some(
                  (s) => s.submissionId === created.submissionId,
                );
                const next = exists
                  ? prev.map((s) =>
                      s.submissionId === created.submissionId ? created : s,
                    )
                  : [created, ...prev];
                return next.sort((a, b) => b.attemptNo - a.attemptNo);
              });
              if (onDismiss) {
                setTimeout(onDismiss, 350);
              }
            }}
          />
        )}
      />
    </AppShell>
  );
}
