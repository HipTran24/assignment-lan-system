import Dropdown from '../components/ui-kit/Dropdown';
import { useRef } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  ArrowRight,
  BookOpen,
  ChevronRight,
  ClipboardList,
  Plus,
  Search,
  Users,
  MoreHorizontal,
  X,
} from 'lucide-react';
import { EmptyState, StatusBadge } from '../components/ui-kit';
import { assignments, courses, attempts, overdue } from './catalog';
import './lists.css';

function normalize(s: string) {
  return s
    .toLowerCase()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replaceAll('đ', 'd')
    .trim();
}

export default function Lists({
  classes,
  student,
}: {
  classes: boolean;
  student: boolean;
}) {
  const [params, setParams] = useSearchParams();
  const dialog = useRef<HTMLDialogElement>(null);
  const query = params.get('q') || '';
  const category = params.get('filter') || 'all';
  const course = params.get('class') || '';
  const sort = params.get('sort') || 'default';
  function update(key: string, value: string) {
    const next = new URLSearchParams(params);
    if (value) next.set(key, value);
    else next.delete(key);
    setParams(next, { replace: true });
  }
  function search(name: string) {
    return (
      <label className="finder">
        <Search size={17} />
        <input
          type="search"
          aria-label={'Tìm kiếm ' + name}
          placeholder={'Tìm kiếm ' + name + '…'}
          value={query}
          onChange={(e) => update('q', e.target.value)}
        />
      </label>
    );
  }
  const list = student ? courses : courses.slice(0, 1);
  if (classes) {
    const options = list.filter(
      (c) =>
        normalize(c.className + ' ' + c.teacherName).includes(
          normalize(query),
        ) &&
        (!course || String(c.classId) === course),
    );
    return (
      <section className="catalog">
        <div className="headline">
          <h1>{student ? 'Lớp học của tôi' : 'Lớp phụ trách'}</h1>
          {student && (
            <button
              className="primary"
              onClick={() => dialog.current?.showModal()}
            >
              <Plus size={17} />
              Tham gia lớp
            </button>
          )}
        </div>
        <dialog className="panel join-preview" ref={dialog}>
          <form method="dialog">
            <h2>
              Tham gia lớp
              <button aria-label="Đóng">
                <X size={20} />
              </button>
            </h2>
            <p>
              Đây là giao diện mẫu. Chức năng tham gia lớp chưa được kết nối.
            </p>
            <label>
              Mã lớp
              <input placeholder="Nhập mã lớp" disabled />
            </label>
            <button className="primary">Đóng</button>
          </form>
        </dialog>
        <div className="filters">
          {search('lớp học')}
          <Dropdown
            label="Lọc lớp học"
            value={course}
            options={{
              '': 'Tất cả lớp',
              ...Object.fromEntries(
                list.map((c) => [
                  c.classId,
                  c.className.split(' - ').at(-1) ?? c.className,
                ]),
              ),
            }}
            onChange={(v) => update('class', v)}
          />
        </div>
        <div className="course-grid">
          {options.map((c) => (
            <article
              key={c.classId}
              className={'panel course-card c' + c.classId}
            >
              <div className="symbol">
                <BookOpen size={21} />
              </div>
              <details>
                <summary aria-label={'Thông tin ' + c.subjectName}>
                  <MoreHorizontal size={19} />
                </summary>
                <p>
                  {assignments.filter((a) => a.classId === c.classId).length}{' '}
                  bài tập
                </p>
              </details>
              <h2>
                <Link
                  to={
                    '/assignments?class=' +
                    c.classId +
                    '&role=' +
                    (student ? 'STUDENT' : 'TEACHER')
                  }
                >
                  {c.subjectName}
                </Link>
              </h2>
              <small>{c.className.split(' - ').at(-1)}</small>
              <p>{c.teacherName}</p>
              <footer>
                <Users size={16} />
                {c.memberCount} sinh viên
                <ArrowRight size={17} />
              </footer>
            </article>
          ))}
        </div>
        {!options.length && (
          <EmptyState>Không tìm thấy lớp phù hợp.</EmptyState>
        )}
      </section>
    );
  }
  const labels = student
    ? { all: 'Tất cả', pending: 'Chưa nộp', done: 'Đã nộp', late: 'Quá hạn' }
    : { all: 'Tất cả', pending: 'Còn hạn', late: 'Đã đóng', done: '' };
  const rows = assignments
    .filter(
      (a) =>
        list.some((c) => c.classId === a.classId) &&
        (!course || String(a.classId) === course) &&
        normalize(a.title + ' ' + a.className).includes(normalize(query)),
    )
    .map((a) => ({
      a,
      status:
        student && attempts[a.assignmentId]
          ? ('done' as const)
          : overdue(a)
            ? ('late' as const)
            : ('pending' as const),
    }));
  const visible = rows.filter(
    (r) => category === 'all' || r.status === category,
  );
  if (sort !== 'default')
    visible.sort((x, y) =>
      sort === 'title'
        ? x.a.title.localeCompare(y.a.title, 'vi')
        : (sort === 'early' ? 1 : -1) *
          (Date.parse(x.a.dueAt) - Date.parse(y.a.dueAt)),
    );
  return (
    <section className="catalog">
      <h1>Bài tập</h1>
      <div className="status-tabs">
        {Object.entries(labels)
          .filter(([, label]) => label)
          .map(([id, label]) => (
            <button
              key={id}
              aria-pressed={category === id}
              onClick={() => update('filter', id)}
            >
              {label} (
              {id === 'all'
                ? rows.length
                : rows.filter((r) => r.status === id).length}
              )
            </button>
          ))}
      </div>
      <div className="filters">
        {search('bài tập')}
        <Dropdown
          label="Lọc theo lớp"
          value={course}
          options={{
            '': 'Tất cả lớp học',
            ...Object.fromEntries(list.map((c) => [c.classId, c.subjectName])),
          }}
          onChange={(v) => update('class', v)}
        />
        <Dropdown
          label="Sắp xếp"
          value={sort}
          options={{
            default: 'Sắp xếp',
            early: 'Hạn gần nhất',
            last: 'Hạn xa nhất',
            title: 'Tên A–Z',
          }}
          onChange={(v) => update('sort', v)}
        />
      </div>
      <div className="panel task-list">
        <div className="task-row list-labels">
          <span>Bài tập</span>
          <span>Hạn nộp</span>
          <span>Trạng thái</span>
        </div>
        {visible.map(({ a, status }) => {
          const [day, time] = new Date(a.dueAt)
            .toLocaleString('sv-SE', { timeZone: 'Asia/Ho_Chi_Minh' })
            .split(' ');
          return (
            <Link
              className="task-row"
              key={a.assignmentId}
              to={'/assignments/' + a.assignmentId + '?' + params.toString()}
            >
              <div className="task-name">
                <span className={'symbol c' + a.classId}>
                  <ClipboardList size={18} />
                </span>
                <div>
                  <strong>{a.title.split(' — ')[0]}</strong>
                  <small>{a.className}</small>
                </div>
              </div>
              <time dateTime={a.dueAt}>
                {day.split('-').reverse().join('/')}
                <small>{time.slice(0, 5)}</small>
              </time>
              <StatusBadge
                tone={
                  status === 'late'
                    ? 'red'
                    : status === 'pending' && student
                      ? 'amber'
                      : 'green'
                }
              >
                {labels[status]}
              </StatusBadge>
              <ChevronRight size={17} />
            </Link>
          );
        })}
        {!visible.length && <EmptyState>Không có bài tập phù hợp.</EmptyState>}
      </div>
    </section>
  );
}
