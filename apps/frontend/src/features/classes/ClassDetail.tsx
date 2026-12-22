import { apiClient } from '../../api/client';
import { LivePage } from '../LivePage';
import { valid, validId } from '../liveData';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Link } from 'react-router-dom';
import {
  ArrowLeft,
  BookOpen,
  ClipboardList,
  Users,
  UserRound,
  Plus,
  Search,
  MoreHorizontal,
  ChevronRight,
  ChevronLeft,
  KeyRound,
  Copy,
  Check,
  UserMinus,
} from 'lucide-react';
import Dropdown from '../../components/ui-kit/Dropdown';
import { EmptyState, StatusBadge } from '../../components/ui-kit';
import '../../preview/lists.css';
import './class-detail.css';

export type Member = {
  id: number;
  name: string;
  code: string;
  email: string;
  removed: boolean;
};
const teacherLabels = {
  all: 'Tất cả trạng thái',
  published: 'Đã công bố',
  draft: 'Bản nháp',
  locked: 'Đã khóa',
  archived: 'Đã lưu trữ',
};
const studentLabels = {
  all: 'Tất cả',
  pending: 'Chưa nộp',
  done: 'Đã nộp',
  late: 'Quá hạn',
};
export type Task = {
  id: number;
  title: string;
  dueAt: string;
  status:
    | Exclude<keyof typeof teacherLabels | keyof typeof studentLabels, 'all'>
    | 'unknown';
  href: string;
};
export type CourseInfo = {
  classId: number;
  className: string;
  subjectName: string;
  teacherName: string;
  memberCount: number;
  archived: boolean;
};
export type TeacherControls = {
  joinCode: string;
  members: Member[];
  readOnly?: boolean;
  requestRemoval?: (member: Member) => void;
  action: (name: string, task?: Task) => void;
};

const clean = (text: string) =>
  text
    .toLowerCase()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replaceAll('đ', 'd')
    .trim();
function Find({
  value,
  set,
  placeholder,
}: {
  value: string;
  set: (text: string) => void;
  placeholder: string;
}) {
  return (
    <label className="finder">
      <Search size={17} />
      <input
        type="search"
        placeholder={placeholder + '…'}
        aria-label={placeholder}
        value={value}
        onChange={(e) => set(e.target.value)}
      />
    </label>
  );
}
function Actions({ label, children }: { label: string; children: ReactNode }) {
  const ref = useRef<HTMLDetailsElement>(null);
  return (
    <details
      className="row-menu"
      ref={ref}
      onBlur={(e) => {
        if (!e.currentTarget.contains(e.relatedTarget))
          e.currentTarget.open = false;
      }}
      onKeyDown={(e) => {
        if (e.key === 'Escape') {
          e.currentTarget.open = false;
          e.currentTarget.querySelector('summary')?.focus();
        }
      }}
    >
      <summary aria-label={'Thao tác ' + label}>
        <MoreHorizontal size={19} />
      </summary>
      <div
        onClick={() => {
          if (ref.current) ref.current.open = false;
        }}
      >
        {children}
      </div>
    </details>
  );
}
function NoResults({ reset }: { reset: () => void }) {
  return (
    <EmptyState>
      Không tìm thấy kết quả.{' '}
      <button className="underline" onClick={reset}>
        Xóa bộ lọc
      </button>
    </EmptyState>
  );
}
function Tasks({
  tasks,
  teacher,
  archived,
}: {
  tasks: Task[];
  teacher?: TeacherControls;
  archived: boolean;
}) {
  const [q, search] = useState('');
  const [filter, setFilter] = useState('all');
  const [sort, setSort] = useState('default');
  const incomplete = tasks.some((t) => t.status === 'unknown');
  const visible = tasks.filter(
    (t) =>
      (filter === 'all' || t.status === filter) &&
      clean(t.title).includes(clean(q)),
  );
  if (sort !== 'default')
    visible.sort((a, b) =>
      sort === 'title'
        ? a.title.localeCompare(b.title, 'vi')
        : (Date.parse(a.dueAt) - Date.parse(b.dueAt)) *
          (sort === 'early' ? 1 : -1),
    );
  return (
    <>
      {!teacher && (
        <>
          <h2 className="class-heading">Bài tập trong lớp</h2>
          <div className="status-tabs">
            {Object.entries(studentLabels).map(([id, label]) => (
              <button
                key={id}
                aria-pressed={filter === id}
                disabled={incomplete && id !== 'all'}
                onClick={() => setFilter(id)}
              >
                {label} (
                {incomplete && id !== 'all'
                  ? '—'
                  : tasks.filter((t) => id === 'all' || t.status === id).length}
                )
              </button>
            ))}
          </div>
        </>
      )}
      <div className="filters">
        <Find value={q} set={search} placeholder="Tìm kiếm bài tập" />
        {teacher ? (
          <>
            <Dropdown
              label="Trạng thái bài tập"
              options={teacherLabels}
              value={filter}
              onChange={setFilter}
            />
            {!archived && (
              <button
                className="primary"
                disabled={teacher.readOnly}
                onClick={() => teacher.action('Tạo bài tập')}
              >
                <Plus size={17} />
                Tạo bài tập
              </button>
            )}
          </>
        ) : (
          <Dropdown
            label="Sắp xếp"
            options={{
              default: 'Sắp xếp',
              early: 'Hạn gần nhất',
              last: 'Hạn xa nhất',
              title: 'Tên A–Z',
            }}
            value={sort}
            onChange={setSort}
          />
        )}
      </div>
      <div className="panel class-table">
        <div className="task-row list-labels">
          <span>Bài tập</span>
          <span>Hạn nộp</span>
          <span>Trạng thái</span>
        </div>
        {!tasks.length ? (
          <EmptyState>Chưa có bài tập trong lớp.</EmptyState>
        ) : !visible.length ? (
          <NoResults
            reset={() => {
              search('');
              setFilter('all');
            }}
          />
        ) : (
          visible.map((t) => {
            const [title, description] = t.title.split(' — ');
            const [day, time] = new Date(t.dueAt)
              .toLocaleString('sv-SE', { timeZone: 'Asia/Ho_Chi_Minh' })
              .split(' ');
            const label =
              t.status === 'unknown'
                ? 'Chưa có dữ liệu'
                : { ...teacherLabels, ...studentLabels }[t.status];
            return (
              <div className="task-row" key={t.id}>
                <Link className="task-name" to={t.href}>
                  <span className="symbol">
                    <ClipboardList size={18} />
                  </span>
                  <div>
                    <strong>{title}</strong>
                    <small>{description}</small>
                  </div>
                </Link>
                <time dateTime={t.dueAt}>
                  {day.split('-').reverse().join('/')}
                  <small>{time.slice(0, 5)}</small>
                </time>
                <StatusBadge
                  tone={
                    ['locked', 'late'].includes(t.status)
                      ? 'red'
                      : t.status === 'pending'
                        ? 'amber'
                        : ['draft', 'archived', 'unknown'].includes(t.status)
                          ? 'blue'
                          : 'green'
                  }
                >
                  {label}
                </StatusBadge>
                {teacher ? (
                  <Actions label={title}>
                    <Link to={t.href}>Xem chi tiết</Link>
                    {t.status !== 'draft' && (
                      <button
                        onClick={() => teacher.action('Quản lý bài nộp', t)}
                      >
                        Quản lý bài nộp
                      </button>
                    )}
                    {!archived &&
                      t.status !== 'archived' &&
                      [
                        'Chỉnh sửa bài tập',
                        t.status === 'draft'
                          ? 'Công bố'
                          : t.status === 'locked'
                            ? 'Mở khóa'
                            : 'Khóa bài tập',
                        'Lưu trữ',
                      ].map((name) => (
                        <button
                          key={name}
                          disabled={teacher.readOnly}
                          onClick={() => teacher.action(name, t)}
                        >
                          {name}
                        </button>
                      ))}
                  </Actions>
                ) : (
                  <ChevronRight size={17} />
                )}
              </div>
            );
          })
        )}
      </div>
    </>
  );
}

export function Members({
  teacher,
  archived,
}: {
  teacher: TeacherControls;
  archived: boolean;
}) {
  const [q, search] = useState('');
  const [filter, setFilter] = useState('active');
  const [page, go] = useState(1);
  const [copied, feedback] = useState('');
  useEffect(() => {
    if (!copied) return;
    const timer = setTimeout(() => feedback(''), 2000);
    return () => clearTimeout(timer);
  }, [copied]);
  async function copy() {
    try {
      await navigator.clipboard.writeText(teacher.joinCode);
      feedback('Đã sao chép');
    } catch {
      feedback('Hãy chọn mã để sao chép');
    }
  }
  const rows = teacher.members.filter(
    (m) =>
      (filter === 'all' || m.removed === (filter === 'removed')) &&
      clean(m.name + ' ' + m.code).includes(clean(q)),
  );
  const count = Math.ceil(rows.length / 10);
  const current = Math.min(page, count || 1);
  const start = (current - 1) * 10;
  return (
    <>
      <div className="join-strip">
        <KeyRound size={21} />
        <div>
          <strong>Mã tham gia lớp</strong>
          <small>
            {archived
              ? 'Lớp đã lưu trữ, không nhận thành viên mới.'
              : 'Chia sẻ mã này với sinh viên để tham gia lớp.'}
          </small>
        </div>
        <code>{teacher.joinCode}</code>
        {!archived && (
          <button disabled={!teacher.joinCode} onClick={copy}>
            {copied === 'Đã sao chép' ? (
              <Check size={16} />
            ) : (
              <Copy size={16} />
            )}
            <span role="status">{copied || 'Sao chép'}</span>
          </button>
        )}
      </div>
      <div className="filters">
        <Find
          value={q}
          set={(v) => {
            search(v);
            go(1);
          }}
          placeholder="Tìm kiếm tên hoặc mã sinh viên"
        />
        <Dropdown
          label="Trạng thái thành viên"
          value={filter}
          options={{
            active: 'Đang tham gia',
            removed: 'Đã loại',
            all: 'Tất cả trạng thái',
          }}
          onChange={(v) => {
            setFilter(v);
            go(1);
          }}
        />
      </div>
      <div className="panel class-table">
        <div className="person list-labels">
          <span>Sinh viên</span>
          <span>MSSV</span>
          <span>Email</span>
        </div>
        {!teacher.members.length ? (
          <EmptyState>Chưa có thành viên trong lớp.</EmptyState>
        ) : !rows.length ? (
          <NoResults
            reset={() => {
              search('');
              setFilter('active');
              go(1);
            }}
          />
        ) : (
          rows.slice(start, start + 10).map((m) => (
            <div className="person" key={m.id}>
              <div>
                <span className={'avatar c' + (10 + (m.id % 3))}>
                  {m.name
                    .split(' ')
                    .slice(-2)
                    .map((n) => n[0])
                    .join('')}
                </span>
                <strong>{m.name}</strong>
              </div>
              <span>{m.code}</span>
              <span>{m.email}</span>
              {m.removed ? (
                <small>Đã loại</small>
              ) : (
                !archived && (
                  <Actions label={m.name}>
                    <button
                      className="remove"
                      disabled={teacher.readOnly}
                      onClick={() => teacher.requestRemoval?.(m)}
                    >
                      <UserMinus size={16} />
                      Loại khỏi lớp
                    </button>
                  </Actions>
                )
              )}
            </div>
          ))
        )}
        {rows.length > 0 && (
          <footer>
            Hiển thị {start + 1}–{Math.min(start + 10, rows.length)} trong{' '}
            {rows.length} sinh viên
            <nav aria-label="Trang thành viên">
              <button
                disabled={current === 1}
                aria-label="Trang trước"
                onClick={() => go(current - 1)}
              >
                <ChevronLeft size={16} />
              </button>
              {Array.from({ length: count }, (_, i) => (
                <button
                  key={i}
                  aria-current={current === i + 1 ? 'page' : undefined}
                  onClick={() => go(i + 1)}
                >
                  {i + 1}
                </button>
              ))}
              <button
                disabled={current === count}
                aria-label="Trang sau"
                onClick={() => go(current + 1)}
              >
                <ChevronRight size={16} />
              </button>
            </nav>
          </footer>
        )}
      </div>
    </>
  );
}

async function submittedAssignments(_classId: number, signal: AbortSignal) {
  const { data } = await apiClient.get('/my-submissions', { signal });
  valid(Array.isArray(data) && data.every((row) => validId(row?.assignmentId)));
  return new Set<number>(data.map((row) => row.assignmentId));
}

function studentTasks(
  tasks: Task[],
  submitted: Set<number>,
  archived: boolean,
): Task[] {
  return tasks.map((task) => ({
    ...task,
    status: submitted.has(task.id)
      ? 'done'
      : archived ||
          task.status === 'late' ||
          Date.parse(task.dueAt) <= Date.now()
        ? 'late'
        : 'pending',
  }));
}

export default function ClassDetail({
  course,
  tasks,
  teacher,
  back,
  memberPanel,
}: {
  course: CourseInfo;
  tasks: Task[];
  teacher?: TeacherControls;
  back: string;
  memberPanel?: ReactNode;
}) {
  const [members, setMembers] = useState(false);
  const group = course.className.split(' - ')[1];
  return (
    <article className={'class-detail catalog c' + course.classId}>
      <Link className="return-list" to={back}>
        <ArrowLeft size={16} />
        Quay lại danh sách lớp
      </Link>
      <header className="panel class-overview">
        <span className="symbol">
          <BookOpen size={26} />
        </span>
        <h1>{course.subjectName}</h1>
        <StatusBadge tone={course.archived ? 'blue' : 'green'}>
          {course.archived ? 'Đã lưu trữ' : 'Đang hoạt động'}
        </StatusBadge>
        {group && <div>Nhóm {group}</div>}
        <div className="class-facts">
          <span>
            <UserRound size={15} />
            {course.teacherName}
          </span>
          <span>
            <Users size={16} />
            {course.memberCount} sinh viên
          </span>
        </div>
      </header>
      {teacher && (
        <div className="status-tabs">
          <button aria-pressed={!members} onClick={() => setMembers(false)}>
            <ClipboardList size={17} /> Bài tập <b>{tasks.length}</b>
          </button>
          <button aria-pressed={members} onClick={() => setMembers(true)}>
            <Users size={17} /> Thành viên <b>{course.memberCount}</b>
          </button>
        </div>
      )}
      {teacher && members ? (
        (memberPanel ?? (
          <Members teacher={teacher} archived={course.archived} />
        ))
      ) : !teacher &&
        tasks.length > 0 &&
        import.meta.env.VITE_USE_MOCK === 'false' ? (
        <LivePage id={course.classId} load={submittedAssignments}>
          {(submitted) => (
            <Tasks
              tasks={studentTasks(tasks, submitted, course.archived)}
              archived={course.archived}
            />
          )}
        </LivePage>
      ) : (
        <Tasks teacher={teacher} tasks={tasks} archived={course.archived} />
      )}
    </article>
  );
}
