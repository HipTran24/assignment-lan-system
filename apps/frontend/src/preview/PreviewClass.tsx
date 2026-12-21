import { useNavigate } from 'react-router-dom';
import { useState, useEffect, useRef } from 'react';
import ClassDetail, {
  type Member,
  type Task,
  type TeacherControls,
} from '../features/classes/ClassDetail';
import { courses, assignments, attempts, overdue } from './catalog';
import { EmptyState, LoadingSkeleton } from '../components/ui-kit';

export function roster(count: number): Member[] {
  const names = ['Trần Thanh Hiệp', 'Kiều Tiên', 'Nguyễn Văn An'];
  const first = [
    'Minh Anh',
    'Gia Huy',
    'Bảo Ngọc',
    'Hoàng Nam',
    'Thanh Hà',
    'Đức Minh',
    'Thảo Vy',
    'Tuấn Kiệt',
  ];
  const last = ['Nguyễn', 'Trần', 'Lê', 'Phạm', 'Đặng'];
  return Array.from({ length: count }, (_, i) => ({
    id: i,
    name: names[i] ?? last[Math.floor(i / 8) % 5] + ' ' + first[i % 8],
    code: String(220001 + i),
    email: ['hiep', 'tien', 'an'][i]
      ? ['hiep', 'tien', 'an'][i] + '@example.edu.vn'
      : 'sv' + (220001 + i) + '@example.edu.vn',
    removed: false,
  }));
}
export default function PreviewClass({
  id,
  teacher,
  state,
  retry,
}: {
  id: number;
  teacher: boolean;
  state: string;
  retry: () => void;
}) {
  const navigate = useNavigate();
  const course = courses.find((c) => c.classId === id);
  const authorized = teacher && course === courses[0];
  const [members, setMembers] = useState(() =>
    authorized && course ? roster(course.memberCount) : [],
  );
  const [target, select] = useState<Member>();
  const [message, notify] = useState('');
  const modal = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    window.scrollTo(0, 0);
  }, [id]);
  useEffect(() => {
    if (target) modal.current?.showModal();
  }, [target]);
  useEffect(() => {
    if (message) {
      const timer = setTimeout(() => notify(''), 4000);
      return () => clearTimeout(timer);
    }
  }, [message]);
  if (!course) return <EmptyState>404 · Không tìm thấy lớp học.</EmptyState>;
  if ((teacher && !authorized) || state === 'forbidden')
    return (
      <div role="alert" className="panel">
        403 · Bạn không có quyền xem lớp này.
      </div>
    );
  if (['loading', 'connecting'].includes(state)) return <LoadingSkeleton />;
  if (['error', 'offline'].includes(state))
    return (
      <div role="alert" className="panel">
        {state === 'offline'
          ? 'LAN_OFFLINE · Mất kết nối máy chủ.'
          : 'HTTP 503 · Không tải được lớp học.'}
        <button className="primary" onClick={retry}>
          Thử lại
        </button>
      </div>
    );
  const archived =
    state === 'archived' ||
    ('status' in course && course.status === 'ARCHIVED');
  const empty = state === 'empty';
  const role = teacher ? 'TEACHER' : 'STUDENT';
  const tasks: Task[] = empty
    ? []
    : assignments
        .filter(
          (a) => a.classId === id && (teacher || a.status === 'PUBLISHED'),
        )
        .map((a) => ({
          id: a.assignmentId,
          title: a.title,
          dueAt: a.dueAt,
          href:
            '/assignments/' +
            a.assignmentId +
            '?role=' +
            role +
            '&fromClass=' +
            id +
            (archived ? '&state=locked&archived=1' : ''),
          status: teacher
            ? a.status === 'DRAFT'
              ? 'draft'
              : a.status === 'ARCHIVED'
                ? 'archived'
                : a.isLocked
                  ? 'locked'
                  : 'published'
            : attempts[a.assignmentId]?.length
              ? 'done'
              : overdue(a) || archived || a.isLocked
                ? 'late'
                : 'pending',
        }));
  const controls: TeacherControls | undefined = authorized
    ? {
        members: empty ? [] : members,
        joinCode: 'joinCode' in course ? course.joinCode : '',
        requestRemoval: select,
        action: (name, task) => {
          if (name === 'Quản lý bài nộp' && task) {
            navigate('/assignments/' + task.id + '/submissions?role=TEACHER');
            return;
          }
          notify('“' + name + '” chưa được kết nối trong bản mẫu lớp học.');
        },
      }
    : undefined;
  return (
    <>
      <ClassDetail
        course={{
          ...course,
          archived,
          memberCount: empty
            ? 0
            : authorized
              ? members.filter((m) => !m.removed).length
              : course.memberCount,
        }}
        tasks={tasks}
        teacher={controls}
        back={'/classes?role=' + role}
      />
      {message && (
        <div role="status" className="class-toast">
          {message}
        </div>
      )}
      {authorized && (
        <dialog
          className="panel remove-preview"
          ref={modal}
          aria-labelledby="remove-title"
          onClose={() => select(undefined)}
        >
          <h2 id="remove-title">Loại sinh viên khỏi lớp?</h2>
          <p>
            Bạn có chắc muốn loại{' '}
            <strong>
              {target?.name} ({target?.code})
            </strong>{' '}
            khỏi lớp {course.className}?
          </p>
          <p>Các bài nộp trước đây vẫn được lưu giữ.</p>
          <small>Chỉ mô phỏng trên màn hình này.</small>
          <footer>
            <button autoFocus onClick={() => modal.current?.close()}>
              Hủy
            </button>
            <button
              onClick={() => {
                if (!target || archived) return;
                setMembers((ms) =>
                  ms.map((m) =>
                    m.id === target.id ? { ...m, removed: true } : m,
                  ),
                );
                notify('Đã loại ' + target.name + ' khỏi lớp mẫu.');
                modal.current?.close();
              }}
            >
              Loại khỏi lớp
            </button>
          </footer>
        </dialog>
      )}
    </>
  );
}
