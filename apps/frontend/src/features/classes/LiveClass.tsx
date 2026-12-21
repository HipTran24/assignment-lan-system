import { useNavigate, useParams } from 'react-router-dom';
import { apiClient } from '../../api/client';
import AppShell from '../../layouts/AppShell';
import type { AssignmentDetailDto } from '../../mocks';
import { LivePage, useConnection } from '../LivePage';
import {
  checkTask,
  classroom,
  session,
  text,
  valid,
  validId,
} from '../liveData';
import ClassDetail, {
  Members,
  type Task,
  type Member,
  type TeacherControls,
} from './ClassDetail';

// The list contract has no required student submission flag yet.
type Summary = AssignmentDetailDto & { hasSubmitted?: boolean };

async function load(id: number, signal: AbortSignal) {
  const user = await session(signal);
  const course = await classroom(id, signal);
  const { data } = await apiClient.get<Summary[]>(
    '/classes/' + id + '/assignments',
    { signal },
  );
  valid(Array.isArray(data));
  const teacher = user.role === 'TEACHER';
  const ids = new Set<number>();
  const tasks: Task[] = [];
  for (const a of data) {
    checkTask(a);
    valid(!ids.has(a.assignmentId) && (a.classId == null || a.classId === id));
    ids.add(a.assignmentId);
    if (!teacher && a.status !== 'PUBLISHED') continue;
    const closed =
      a.isLocked ||
      course.status === 'ARCHIVED' ||
      Date.now() >= Date.parse(a.lateUntil || a.dueAt);
    const status: Task['status'] = teacher
      ? a.status === 'DRAFT'
        ? 'draft'
        : a.status === 'ARCHIVED'
          ? 'archived'
          : a.isLocked
            ? 'locked'
            : 'published'
      : a.hasSubmitted === true
        ? 'done'
        : a.hasSubmitted !== false
          ? 'unknown'
          : closed
            ? 'late'
            : 'pending';
    tasks.push({
      id: a.assignmentId,
      title: a.title,
      dueAt: a.dueAt,
      href: '/assignments/' + a.assignmentId,
      status,
    });
  }
  return { user, course, tasks };
}

// Isolate the proposed T2-4 response until the team finalizes the DTO.
async function loadMembers(id: number, signal: AbortSignal): Promise<Member[]> {
  const { data } = await apiClient.get('/classes/' + id + '/members', {
    signal,
  });
  valid(Array.isArray(data));
  const ids = new Set<number>();
  return data.map((m) => {
    valid(
      m &&
        validId(m.studentId) &&
        !ids.has(m.studentId) &&
        text(m.studentCode) &&
        text(m.fullName) &&
        (m.email == null || text(m.email)) &&
        ['ACTIVE', 'REMOVED'].includes(m.status),
    );
    ids.add(m.studentId);
    return {
      id: m.studentId,
      name: m.fullName,
      code: m.studentCode,
      email: m.email ?? '—',
      removed: m.status === 'REMOVED',
    };
  });
}

export default function LiveClass() {
  const { classId } = useParams();
  const navigate = useNavigate();
  const connection = useConnection();
  return (
    <LivePage id={Number(classId)} load={load}>
      {({ user, course, tasks }) => {
        const archived = course.status === 'ARCHIVED';
        const teacher: TeacherControls | undefined =
          user.role === 'TEACHER'
            ? {
                members: [],
                joinCode: course.joinCode,
                readOnly: true,
                action(name, task) {
                  if (task && name === 'Quản lý bài nộp')
                    navigate('/assignments/' + task.id + '/submissions');
                },
              }
            : undefined;
        return (
          <AppShell user={user} courses={[course]} connection={connection}>
            <ClassDetail
              course={{ ...course, archived }}
              tasks={tasks}
              teacher={teacher}
              back="/classes"
              memberPanel={
                teacher && (
                  <LivePage id={course.classId} load={loadMembers}>
                    {(members) => (
                      <Members
                        teacher={{ ...teacher, members }}
                        archived={archived}
                      />
                    )}
                  </LivePage>
                )
              }
            />
          </AppShell>
        );
      }}
    </LivePage>
  );
}
