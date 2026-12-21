import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { isMockMode } from '../api/client';
import { parseProblemDetail, type ApiProblemDetail } from '../api/problemDetail';
import { assignmentApi, classApi } from '../api/services';
import { ErrorPanel } from '../components/logic/ErrorPanel';
import { LoadingSkeleton } from '../components/ui-kit';
import ClassDetail, {
  type Task,
  type TeacherControls,
} from '../features/classes/ClassDetail';
import LiveClass from '../features/classes/LiveClass';
import { useConnection } from '../features/LivePage';
import AppShell from '../layouts/AppShell';
import type { AssignmentDetailDto, ClassSummaryDto } from '../mocks';
import { useAuth } from '../stores/authStore';

function toTask(
  a: AssignmentDetailDto,
  isTeacher: boolean,
  archivedClass: boolean,
): Task {
  const closed =
    a.isLocked ||
    archivedClass ||
    Date.now() >= Date.parse(a.lateUntil || a.dueAt);

  const status: Task['status'] = isTeacher
    ? a.status === 'DRAFT'
      ? 'draft'
      : a.status === 'ARCHIVED'
        ? 'archived'
        : a.isLocked
          ? 'locked'
          : 'published'
    : closed
      ? 'late'
      : 'pending';

  return {
    id: a.assignmentId,
    title: a.title,
    dueAt: a.dueAt,
    href: `/assignments/${a.assignmentId}`,
    status,
  };
}

function MockClassDetailView() {
  const { classId } = useParams();
  const { user } = useAuth();
  const navigate = useNavigate();
  const connection = useConnection();

  const numericId = Number(classId);
  const [courses, setCourses] = useState<ClassSummaryDto[]>([]);
  const [course, setCourse] = useState<ClassSummaryDto | null>(null);
  const [tasks, setTasks] = useState<Task[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<ApiProblemDetail | null>(null);

  const load = useCallback(async () => {
    if (!user) return;
    if (!Number.isSafeInteger(numericId) || numericId <= 0) {
      setError({
        status: 404,
        code: 'INVALID_CLASS_ID',
        title: 'Đường dẫn lớp học không hợp lệ',
        detail: 'Mã lớp học phải là số nguyên dương.',
        timestamp: new Date().toISOString(),
      });
      setLoading(false);
      return;
    }

    setLoading(true);
    setError(null);
    try {
      const [classList, assignmentList] = await Promise.all([
        classApi.list(user),
        assignmentApi.listByClass(numericId),
      ]);
      const found = classList.find((c) => c.classId === numericId);
      if (!found) {
        setError({
          status: 404,
          code: 'CLASS_NOT_FOUND',
          title: 'Không tìm thấy lớp học',
          detail: `Lớp học #${numericId} không tồn tại hoặc bạn chưa tham gia lớp này.`,
          timestamp: new Date().toISOString(),
        });
        setCourse(null);
      } else {
        const isTeacher = user.role === 'TEACHER';
        const visibleAssignments = isTeacher
          ? assignmentList
          : assignmentList.filter((a) => a.status === 'PUBLISHED');
        setCourses(classList);
        setCourse(found);
        setTasks(
          visibleAssignments.map((a) =>
            toTask(a, isTeacher, found.status === 'ARCHIVED'),
          ),
        );
      }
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

  if (error || !course) {
    return (
      <AppShell user={user} courses={courses} connection={connection}>
        <ErrorPanel error={error} onRetry={() => void load()} />
      </AppShell>
    );
  }

  const archived = course.status === 'ARCHIVED';
  const teacherControls: TeacherControls | undefined =
    user.role === 'TEACHER'
      ? {
          members: [
            {
              id: 3,
              name: 'Trần Thanh Hiệp',
              code: '220001',
              email: 'hiep.220001@example.edu.vn',
              removed: false,
            },
            {
              id: 4,
              name: 'Nguyễn Gia Bảo',
              code: '220002',
              email: 'bao.220002@example.edu.vn',
              removed: false,
            },
          ],
          joinCode: course.joinCode,
          readOnly: true,
          action(name, task) {
            if (task && name === 'Quản lý bài nộp') {
              navigate(`/assignments/${task.id}/submissions`);
            }
          },
        }
      : undefined;

  return (
    <AppShell user={user} courses={courses} connection={connection}>
      <ClassDetail
        course={{ ...course, archived }}
        tasks={tasks}
        teacher={teacherControls}
        back="/classes"
      />
    </AppShell>
  );
}

export default function ClassDetailRoute() {
  return isMockMode() ? <MockClassDetailView /> : <LiveClass />;
}
