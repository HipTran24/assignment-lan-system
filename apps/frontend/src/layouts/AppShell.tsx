import { Fragment, useState, type ReactNode } from 'react';
import { Link, useLocation } from 'react-router-dom';
import {
  Users,
  ScrollText,
  Activity,
  GraduationCap,
  PanelLeft,
  BookOpen,
  ClipboardList,
  History,
  Network,
  ChevronDown,
  ChevronRight,
  Files,
  X,
  Menu,
} from 'lucide-react';
import '../styles/assignment.css';
import { type UserDto } from '../mocks';

const adminPages = [
  { path: '/admin/users', label: 'Tài khoản', Icon: Users },
  { path: '/admin/subjects', label: 'Môn học', Icon: BookOpen },
  { path: '/admin/logs', label: 'Nhật ký hệ thống', Icon: ScrollText },
  { path: '/admin/system', label: 'Trạng thái hệ thống', Icon: Activity },
];
const roles = {
  STUDENT: 'Sinh viên',
  TEACHER: 'Giảng viên',
  ADMIN: 'Quản trị viên',
};
const states = {
  normal: 'Đã kết nối',
  connecting: 'Đang kết nối',
  offline: 'Mất kết nối',
};

export default function AppShell({
  user,
  courses,
  current,
  roleQuery = '',
  connection,
  children,
}: {
  user: UserDto;
  courses: { classId: number; className: string; subjectName: string }[];
  current?: { title: string };
  roleQuery?: string;
  connection: keyof typeof states;
  children: ReactNode;
}) {
  const [compact, setCompact] = useState(false);
  const [menu, setMenu] = useState(false);
  const { pathname, hash, search } = useLocation();
  const grading = pathname.endsWith('/submissions');
  const selectedCourse = courses.find(
    (c) =>
      pathname === '/classes/' + c.classId || (grading && c === courses[0]),
  );
  const admin = user.role === 'ADMIN';
  const student = user.role === 'STUDENT';
  const page =
    (hash === '#history' ||
      (!current && new URLSearchParams(search).get('filter') === 'done')) &&
    student
      ? 'history'
      : pathname === '/classes'
        ? 'course'
        : grading || pathname.startsWith('/classes/')
          ? 'class-detail'
          : 'assignment';

  const entries = [
    { id: 'course', label: 'Lớp học', Icon: BookOpen },
    { id: 'assignment', label: 'Bài tập', Icon: ClipboardList },
    ...(student
      ? [{ id: 'history', label: 'Lịch sử nộp', Icon: History }]
      : current && !grading
        ? [{ id: 'resources', label: 'Tệp đề', Icon: Files }]
        : []),
  ];
  return (
    <div
      className={'shell' + (compact ? ' compact' : '')}
      onKeyDown={(e) => {
        if (e.key === 'Escape') setMenu(false);
      }}
    >
      <a className="skip" href="#main">
        Đến nội dung chính
      </a>
      <aside className={'rail' + (menu ? ' expanded' : '')}>
        <div className="brand">
          <span className="logo">
            <GraduationCap size={24} />
          </span>
          <span>LANClass</span>
          <button
            className="collapse-nav"
            aria-label={compact ? 'Mở rộng menu' : 'Thu gọn menu'}
            onClick={() => setCompact(!compact)}
          >
            <PanelLeft size={18} />
          </button>
          <button
            className="mobile"
            aria-expanded={menu}
            aria-label="Menu"
            onClick={() => setMenu(!menu)}
          >
            {menu ? <X /> : <Menu />}
          </button>
        </div>
        <nav aria-label="Điều hướng chính" onClick={() => setMenu(false)}>
          {admin ? (
            <>
              {['Quản lý', 'Hệ thống'].map((group, i) => (
                <Fragment key={group}>
                  {i === 1 && <hr />}
                  <small>{group}</small>
                  {adminPages
                    .slice(i * 2, i * 2 + 2)
                    .map(({ path, label, Icon }) => (
                      <Link
                        key={path}
                        to={path}
                        aria-label={label}
                        title={label}
                        aria-current={pathname === path ? 'page' : undefined}
                      >
                        <Icon size={18} />
                        <span>{label}</span>
                      </Link>
                    ))}
                </Fragment>
              ))}
            </>
          ) : (
            <>
              {entries.map(({ id, label, Icon }) => (
                <Link
                  key={id}
                  title={label}
                  aria-label={label}
                  aria-current={page === id ? 'page' : undefined}
                  to={
                    id === 'course'
                      ? '/classes' + roleQuery
                      : id === 'assignment'
                        ? '/assignments' + roleQuery
                        : current
                          ? { search, hash: '#' + id }
                          : '/assignments' +
                            roleQuery +
                            (roleQuery ? '&' : '?') +
                            'filter=done'
                  }
                >
                  <Icon size={18} />
                  <span>{label}</span>
                </Link>
              ))}
              <hr />
              <small>{student ? 'Lớp học của tôi' : 'Lớp phụ trách'}</small>
              {courses.map((c) => (
                <Link
                  className={'course-label c' + c.classId}
                  key={c.classId}
                  title={c.className}
                  aria-current={selectedCourse === c ? 'page' : undefined}
                  to={'/classes/' + c.classId + roleQuery}
                >
                  <i />
                  <span>{c.subjectName}</span>
                </Link>
              ))}
            </>
          )}
        </nav>
      </aside>
      <div className="min-w-0">
        <header className="top">
          {admin ? (
            <div className="crumb">
              <Link to="/admin/users">Quản trị</Link>
              <ChevronRight />
              <strong>
                {adminPages.find((p) => p.path === pathname)?.label}
              </strong>
            </div>
          ) : (
            <div className="crumb">
              {selectedCourse ? (
                <>
                  <Link to={'/classes' + roleQuery}>Lớp học</Link>
                  <ChevronRight />
                  <strong>{selectedCourse.subjectName}</strong>
                  {grading && (
                    <>
                      <ChevronRight />
                      <strong>Quản lý bài nộp</strong>
                    </>
                  )}
                </>
              ) : pathname === '/classes' ? (
                <strong>Lớp học</strong>
              ) : (
                <>
                  <Link to={'/assignments' + search}>Bài tập</Link>
                  {current && (
                    <>
                      <ChevronRight />
                      <strong>{current.title.split(' — ')[0]}</strong>
                    </>
                  )}
                </>
              )}
            </div>
          )}
          <span
            role="status"
            title={
              roleQuery
                ? 'Trạng thái LAN mô phỏng'
                : 'Trạng thái mạng của trình duyệt'
            }
            className={'lan ' + connection}
          >
            <Network size={15} />
            LAN · {states[connection]}
          </span>
          <details className="profile">
            <summary title="Tài khoản">
              <span className="avatar">
                {user.fullName
                  .split(' ')
                  .slice(-2)
                  .map((s) => s[0])
                  .join('')
                  .toUpperCase()}
              </span>
              <span>
                {user.fullName}
                <small>{roles[user.role]}</small>
              </span>
              <ChevronDown size={15} />
            </summary>
            <div className="panel">
              <strong>{user.fullName}</strong>
              <p>
                {roles[user.role]} · {user.username}
              </p>
            </div>
          </details>
        </header>
        <main id="main" tabIndex={-1}>
          {children}
        </main>
      </div>
    </div>
  );
}
