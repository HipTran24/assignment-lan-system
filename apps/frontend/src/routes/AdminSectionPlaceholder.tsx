import { Link } from 'react-router-dom';
import { FolderKanban, KeyRound, ScrollText, ShieldCheck } from 'lucide-react';
import { StatusBadge } from '../components/ui-kit';
import { useConnection } from '../features/LivePage';
import AppShell from '../layouts/AppShell';
import { useAuth } from '../stores/authStore';

export default function AdminSectionPlaceholder({
  title,
  description,
}: {
  title: string;
  description: string;
}) {
  const { user } = useAuth();
  const connection = useConnection();

  if (!user) return null;

  return (
    <AppShell user={user} courses={[]} connection={connection}>
      <section className="mx-auto max-w-4xl space-y-5">
        <div>
          <h1 className="text-2xl font-semibold tracking-tight text-[var(--color-text)]">
            {title}
          </h1>
          <p className="mt-1 text-sm text-[var(--color-text-muted)]">
            {description}
          </p>
        </div>

        <div className="grid gap-4 md:grid-cols-2">
          <section className="rounded-xl border border-[var(--color-border)] bg-[var(--color-surface)] p-5 space-y-3">
            <div className="flex items-center justify-between">
              <h2 className="flex items-center gap-2 text-base font-semibold text-[var(--color-text)]">
                <ShieldCheck size={18} className="text-[var(--color-primary)]" />
                Chính sách xác thực nội bộ LAN
              </h2>
              <StatusBadge tone="green">Đang kích hoạt</StatusBadge>
            </div>
            <dl className="divide-y divide-[var(--color-border)] text-sm">
              <div className="flex items-center justify-between py-2">
                <dt className="text-[var(--color-text-muted)]">Thuật toán băm mật khẩu</dt>
                <dd className="font-mono-code text-xs font-medium">BCrypt (cost = 10)</dd>
              </div>
              <div className="flex items-center justify-between py-2">
                <dt className="text-[var(--color-text-muted)]">Phiên & Chống CSRF</dt>
                <dd className="font-mono-code text-xs font-medium">HttpSession + X-XSRF-TOKEN</dd>
              </div>
              <div className="flex items-center justify-between py-2">
                <dt className="text-[var(--color-text-muted)]">Chống dò mật khẩu</dt>
                <dd className="font-mono-code text-xs font-medium">Khóa 5 phút sau 5 lần sai (423)</dd>
              </div>
              <div className="flex items-center justify-between py-2">
                <dt className="text-[var(--color-text-muted)]">Tài khoản quản trị hiện tại</dt>
                <dd className="font-mono-code text-xs font-medium">{user.username}</dd>
              </div>
            </dl>
          </section>

          <section className="rounded-xl border border-[var(--color-border)] bg-[var(--color-surface)] p-5 space-y-3">
            <h2 className="flex items-center gap-2 text-base font-semibold text-[var(--color-text)]">
              <KeyRound size={18} className="text-[var(--color-primary)]" />
              Tra cứu & Giám sát tài khoản
            </h2>
            <p className="text-sm leading-relaxed text-[var(--color-text-muted)]">
              Danh sách sinh viên theo từng lớp học được tra cứu trực tiếp tại mục{' '}
              <strong>Lớp học toàn trường</strong>, và mọi sự kiện đăng nhập, khóa tài
              khoản (<code className="font-mono-code">LOCK_USER</code>) hoặc truy cập
              trái phép (<code className="font-mono-code">ACCESS_DENIED</code>) đều
              được ghi bất biến vào <strong>Nhật ký hệ thống</strong>.
            </p>
            <div className="flex flex-wrap gap-2.5 pt-1">
              <Link
                to="/classes"
                className="inline-flex h-9 items-center gap-1.5 rounded-lg bg-[var(--color-primary)] px-3.5 text-xs font-medium text-white hover:bg-[var(--color-primary-hover)]"
              >
                <FolderKanban size={14} aria-hidden="true" />
                Danh sách lớp & Sinh viên
              </Link>
              <Link
                to="/admin/logs"
                className="inline-flex h-9 items-center gap-1.5 rounded-lg border border-[var(--color-border-strong)] bg-white px-3.5 text-xs font-medium text-[var(--color-text)] hover:bg-[var(--color-control-hover)]"
              >
                <ScrollText size={14} aria-hidden="true" />
                Nhật ký đăng nhập & Bảo mật
              </Link>
            </div>
          </section>
        </div>
      </section>
    </AppShell>
  );
}
