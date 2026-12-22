import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import {
  createProblemDetail,
  parseProblemDetail,
  type ApiProblemDetail,
} from '../api/problemDetail';
import { assignmentApi, classApi } from '../api/services';
import { ConfirmDialog } from '../components/logic/ConfirmDialog';
import { ErrorPanel } from '../components/logic/ErrorPanel';
import { LoadingSkeleton } from '../components/ui-kit';
import { AssignmentFormModal } from '../features/assignments/AssignmentFormModal';
import ClassDetail, {
  type Member,
  type Task,
  type TeacherControls,
} from '../features/classes/ClassDetail';
import { useConnection } from '../features/LivePage';
import AppShell from '../layouts/AppShell';
import type {
  AssignmentDetailDto,
  ClassMemberDto,
  ClassSummaryDto,
} from '../mocks';
import { useAuth } from '../stores/authStore';

function toTask(
  a: AssignmentDetailDto,
  isStaff: boolean,
  isAdmin: boolean,
  archivedClass: boolean,
): Task {
  const closed =
    a.isLocked ||
    archivedClass ||
    Date.now() >= Date.parse(a.lateUntil || a.dueAt);

  const status: Task['status'] = isStaff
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
    href: isAdmin ? `/classes/${a.classId}` : `/assignments/${a.assignmentId}`,
    status,
  };
}

function mapMember(dto: ClassMemberDto): Member {
  return {
    id: dto.studentId,
    name: dto.fullName,
    code: dto.studentCode,
    email: dto.email ?? '—',
    removed: dto.status === 'REMOVED',
  };
}

type PendingTaskAction = {
  type: 'publish' | 'lock' | 'unlock' | 'archive';
  task: Task;
};

/**
 * Trang chi tiet lop /classes/:classId ket noi ca Mock Mode lan Live API:
 * - Hien thi ClassDetail + tab Bai tap + tab Thanh vien cua Tien
 * - Tich hop Modal Tao/Sua bai tap (AssignmentFormModal) + upload/xoa tep de
 * - Tich hop ConfirmDialog cho Cong bo, Khoa/Mo khoa, Luu tru bai tap & Loai sinh vien (REMOVED)
 */
export default function ClassDetailRoute() {
  const { classId } = useParams();
  const { user } = useAuth();
  const navigate = useNavigate();
  const connection = useConnection();

  const numericId = Number(classId);
  const [courses, setCourses] = useState<ClassSummaryDto[]>([]);
  const [course, setCourse] = useState<ClassSummaryDto | null>(null);
  const [tasks, setTasks] = useState<Task[]>([]);
  const [members, setMembers] = useState<Member[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<ApiProblemDetail | null>(null);
  const [actionError, setActionError] = useState<ApiProblemDetail | null>(null);

  // Modal Tao / Sua bai tap
  const [modalOpen, setModalOpen] = useState(false);
  const [modalMode, setModalMode] = useState<'create' | 'edit'>('create');
  const [editingAssignment, setEditingAssignment] =
    useState<AssignmentDetailDto | null>(null);

  // ConfirmDialog cho thao tac bai tap (Cong bo / Khoa / Mo khoa / Luu tru)
  const [pendingAction, setPendingAction] =
    useState<PendingTaskAction | null>(null);
  const [actionBusy, setActionBusy] = useState(false);

  // ConfirmDialog cho loai sinh vien (DELETE /classes/{id}/members/{studentId})
  const [removalTarget, setRemovalTarget] = useState<Member | null>(null);
  const [removalBusy, setRemovalBusy] = useState(false);

  const load = useCallback(async () => {
    if (!user) return;
    if (!Number.isSafeInteger(numericId) || numericId <= 0) {
      setError(
        createProblemDetail(
          404,
          'INVALID_CLASS_ID',
          'Mã lớp học phải là số nguyên dương.',
        ),
      );
      setLoading(false);
      return;
    }

    setLoading(true);
    setError(null);
    try {
      const isTeacher = user.role === 'TEACHER';
      const isAdmin = user.role === 'ADMIN';
      const isStaff = isTeacher || isAdmin;
      const [classList, assignmentList, memberList] = await Promise.all([
        classApi.list(user),
        assignmentApi.listByClass(numericId),
        isStaff
          ? classApi.listMembers(numericId).catch(() => [])
          : Promise.resolve([]),
      ]);

      const found = classList.find((c) => c.classId === numericId);
      if (!found) {
        setError(
          createProblemDetail(
            404,
            'CLASS_NOT_FOUND',
            `Lớp học #${numericId} không tồn tại hoặc bạn không có quyền xem lớp này.`,
          ),
        );
        setCourse(null);
      } else {
        const visibleAssignments = isStaff
          ? assignmentList
          : assignmentList.filter((a) => a.status === 'PUBLISHED');
        setCourses(classList);
        setCourse(found);
        setTasks(
          visibleAssignments.map((a) =>
            toTask(a, isStaff, isAdmin, found.status === 'ARCHIVED'),
          ),
        );
        setMembers(memberList.map(mapMember));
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

  const handleTeacherAction = async (name: string, task?: Task) => {
    setActionError(null);
    if (name === 'Tạo bài tập') {
      setEditingAssignment(null);
      setModalMode('create');
      setModalOpen(true);
      return;
    }
    if (!task) return;

    if (name === 'Quản lý bài nộp') {
      navigate(`/assignments/${task.id}/submissions`);
      return;
    }
    if (name === 'Chỉnh sửa bài tập') {
      try {
        const detail = await assignmentApi.getDetail(task.id);
        setEditingAssignment(detail);
        setModalMode('edit');
        setModalOpen(true);
      } catch (err) {
        setActionError(parseProblemDetail(err));
      }
      return;
    }
    if (name === 'Công bố') {
      setPendingAction({ type: 'publish', task });
      return;
    }
    if (name === 'Khóa bài tập') {
      setPendingAction({ type: 'lock', task });
      return;
    }
    if (name === 'Mở khóa') {
      setPendingAction({ type: 'unlock', task });
      return;
    }
    if (name === 'Lưu trữ') {
      setPendingAction({ type: 'archive', task });
    }
  };

  const handleConfirmTaskAction = async () => {
    if (!pendingAction) return;
    setActionBusy(true);
    setActionError(null);
    try {
      const { type, task } = pendingAction;
      if (type === 'publish') {
        await assignmentApi.publish(user, task.id);
      } else if (type === 'lock') {
        await assignmentApi.lock(user, task.id, true);
      } else if (type === 'unlock') {
        await assignmentApi.lock(user, task.id, false);
      } else if (type === 'archive') {
        await assignmentApi.archive(user, task.id);
      }
      setPendingAction(null);
      await load();
    } catch (err) {
      setActionError(parseProblemDetail(err));
      setPendingAction(null);
    } finally {
      setActionBusy(false);
    }
  };

  const handleConfirmRemoveMember = async () => {
    if (!removalTarget) return;
    setRemovalBusy(true);
    setActionError(null);
    try {
      await classApi.removeMember(user, course.classId, removalTarget.id);
      setMembers((prev) =>
        prev.map((m) =>
          m.id === removalTarget.id ? { ...m, removed: true } : m,
        ),
      );
      setCourse((prev) =>
        prev
          ? { ...prev, memberCount: Math.max(0, prev.memberCount - 1) }
          : prev,
      );
      setRemovalTarget(null);
    } catch (err) {
      setActionError(parseProblemDetail(err));
      setRemovalTarget(null);
    } finally {
      setRemovalBusy(false);
    }
  };

  const teacherControls: TeacherControls | undefined =
    user.role === 'TEACHER'
      ? {
          members,
          joinCode: course.joinCode,
          readOnly: false,
          requestRemoval: (member) => {
            setActionError(null);
            setRemovalTarget(member);
          },
          action: (name, task) => {
            void handleTeacherAction(name, task);
          },
        }
      : user.role === 'ADMIN'
        ? {
            members,
            joinCode: course.joinCode,
            readOnly: true,
            action: () => {},
          }
        : undefined;

  return (
    <AppShell user={user} courses={courses} connection={connection}>
      {actionError && (
        <div className="mb-4">
          <ErrorPanel
            compact
            error={actionError}
            onDismiss={() => setActionError(null)}
          />
        </div>
      )}

      <ClassDetail
        course={{ ...course, archived }}
        tasks={tasks}
        teacher={teacherControls}
        back="/classes"
      />

      {user.role === 'TEACHER' && (
        <AssignmentFormModal
          open={modalOpen}
          mode={modalMode}
          classId={course.classId}
          user={user}
          initialAssignment={editingAssignment}
          onClose={() => setModalOpen(false)}
          onSaved={() => {
            void load();
          }}
        />
      )}

      <ConfirmDialog
        open={pendingAction !== null}
        title={
          pendingAction?.type === 'publish'
            ? 'Công bố bài tập?'
            : pendingAction?.type === 'lock'
              ? 'Khóa nhận bài tập?'
              : pendingAction?.type === 'unlock'
                ? 'Mở khóa nhận bài tập?'
                : 'Lưu trữ bài tập?'
        }
        description={
          pendingAction?.type === 'publish'
            ? `Bài tập "${pendingAction.task.title}" sẽ hiển thị cho toàn bộ sinh viên đang tham gia trong lớp.`
            : pendingAction?.type === 'lock'
              ? `Sinh viên sẽ không thể nộp bài cho "${pendingAction.task.title}" khi đang khóa.`
              : pendingAction?.type === 'unlock'
                ? `Mở lại quyền nộp bài cho "${pendingAction.task.title}" theo hạn hiện tại.`
                : `Lưu trữ "${pendingAction?.task.title ?? ''}" sẽ ngừng nhận bài mới nhưng giữ nguyên toàn bộ bài nộp và điểm cũ.`
        }
        confirmLabel={
          pendingAction?.type === 'publish'
            ? 'Công bố'
            : pendingAction?.type === 'lock'
              ? 'Khóa bài tập'
              : pendingAction?.type === 'unlock'
                ? 'Mở khóa'
                : 'Lưu trữ'
        }
        tone={
          pendingAction?.type === 'archive' || pendingAction?.type === 'lock'
            ? 'warning'
            : 'primary'
        }
        loading={actionBusy}
        onConfirm={handleConfirmTaskAction}
        onCancel={() => setPendingAction(null)}
      />

      <ConfirmDialog
        open={removalTarget !== null}
        title="Loại sinh viên khỏi lớp?"
        description={`Sinh viên ${removalTarget?.name ?? ''} (${removalTarget?.code ?? ''}) sẽ chuyển sang trạng thái REMOVED và không thể nộp bài mới trong lớp này.`}
        details="Toàn bộ lịch sử phiên bản bài nộp (AttemptNo) và điểm số cũ của sinh viên vẫn được giữ nguyên. Nếu lớp vẫn đang mở, sinh viên có thể tham gia lại bằng mã lớp."
        confirmLabel="Loại khỏi lớp"
        tone="danger"
        loading={removalBusy}
        onConfirm={handleConfirmRemoveMember}
        onCancel={() => setRemovalTarget(null)}
      />
    </AppShell>
  );
}
