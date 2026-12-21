import type { ReactNode } from 'react';
import {
  GraduationCap,
  BookOpen,
  ClipboardList,
  History,
  Upload,
  Network,
  Users,
  LayoutGrid,
} from 'lucide-react';
import { mockSystemStatus, type UserDto } from '../mocks';

const roles = {
  STUDENT: 'Sinh viên',
  TEACHER: 'Giảng viên',
  ADMIN: 'Quản trị viên',
};
export default function AppShell({
  user,
  connection,
  children,
}: {
  user: UserDto;
  connection: 'normal' | 'connecting' | 'offline';
  children: ReactNode;
}) {
  const student = user.role === 'STUDENT';
  return (
    <div className="shell">
      <a className="skip" href="#main">
        Đến nội dung chính
      </a>
      <aside className="rail">
        <div className="brand">
          <GraduationCap size={32} /> LAN<span>Class</span>
        </div>
        <nav aria-label="Điều hướng chính">
          {user.role === 'ADMIN' ? (
            <>
              <a href="/admin/users">
                <Users />
                Tài khoản
              </a>
              <a href="/admin/subjects">
                <LayoutGrid />
                Môn học
              </a>
            </>
          ) : (
            <>
              <a href="#course">
                <BookOpen />
                Lớp học
              </a>
              <a aria-current="page" href="#main">
                <ClipboardList />
                Bài tập
              </a>
              {student ? (
                <>
                  <a href="#submit">
                    <Upload />
                    Nộp bài
                  </a>
                  <a href="#history">
                    <History />
                    Lịch sử nộp
                  </a>
                </>
              ) : (
                <a href="#resources">
                  <Upload />
                  Tệp đề
                </a>
              )}
            </>
          )}
        </nav>
      </aside>
      <div className="min-w-0">
        <header className="top">
          <span className="hidden sm:block font-semibold">
            Hệ thống nộp bài tập
          </span>
          <span
            role="status"
            className={'lan ' + connection}
            title={mockSystemStatus.lanIp}
          >
            <Network size={16} /> LAN ·{' '}
            {connection === 'normal'
              ? 'Đã kết nối'
              : connection === 'connecting'
                ? 'Đang kết nối'
                : 'Mất kết nối'}{' '}
            (mẫu)
          </span>
          <span className="avatar">
            {user.fullName
              .split(' ')
              .slice(-2)
              .map((s) => s[0])
              .join('')}
          </span>
          <div>
            <strong>{user.fullName}</strong>
            <small className="block">{roles[user.role]}</small>
          </div>
        </header>
        <main id="main" tabIndex={-1}>
          {children}
        </main>
      </div>
    </div>
  );
}
