import { Link, useNavigate } from 'react-router-dom';
import { LogOut } from 'lucide-react';
import { EmptyState } from '../components/ui-kit';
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
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const connection = useConnection();

  if (!user) return null;

  return (
    <AppShell user={user} courses={[]} connection={connection}>
      <section className="mx-auto max-w-4xl space-y-4">
        <div className="flex items-center justify-between gap-3">
          <div>
            <h1 className="text-2xl font-semibold text-[var(--color-text)]">
              {title}
            </h1>
            <p className="mt-1 text-sm text-[var(--color-text-muted)]">
              {description}
            </p>
          </div>
          <button
            type="button"
            onClick={async () => {
              await logout();
              navigate('/login', { replace: true });
            }}
            className="inline-flex h-10 items-center gap-1.5 rounded-lg border border-[var(--color-border-strong)] bg-white px-3.5 text-sm font-medium hover:bg-[var(--color-control-hover)]"
          >
            <LogOut size={15} aria-hidden="true" />
            Đăng xuất
          </button>
        </div>

        <div className="panel space-y-3 text-center">
          <EmptyState>
            Màn hình quản trị này sẽ được nối API thật ở Giai đoạn 2 (
            <code className="font-mono-code">feat/ui-admin-bao</code>).
          </EmptyState>
          <Link
            to="/admin/system"
            className="inline-flex h-10 items-center justify-center rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white hover:bg-[var(--color-primary-hover)]"
          >
            Xem Trạng thái máy chủ LAN (/admin/system)
          </Link>
        </div>
      </section>
    </AppShell>
  );
}
