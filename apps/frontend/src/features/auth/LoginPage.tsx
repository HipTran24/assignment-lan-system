import { useState, type FormEvent } from 'react';
import { Navigate, useLocation, useNavigate } from 'react-router-dom';
import {
  Eye,
  EyeOff,
  GraduationCap,
  Lock,
  LogIn,
  Network,
  User,
} from 'lucide-react';
import { isMockMode } from '../../api/client';
import { ErrorPanel } from '../../components/logic/ErrorPanel';
import type { Role } from '../../mocks';
import { getDefaultHomePath } from '../../routes/PermissionGate';
import { useAuth } from '../../stores/authStore';

interface LocationState {
  from?: { pathname?: string; search?: string };
}

const DEMO_ACCOUNTS: ReadonlyArray<{
  role: Role;
  label: string;
  username: string;
  password: string;
}> = [
  {
    role: 'STUDENT',
    label: 'Sinh viên',
    username: 'sv220001',
    password: 'Student@123',
  },
  {
    role: 'TEACHER',
    label: 'Giảng viên',
    username: 'gv.nguyen',
    password: 'Teacher@123',
  },
  {
    role: 'ADMIN',
    label: 'Quản trị viên',
    username: 'admin',
    password: 'Admin@123',
  },
];

export default function LoginPage() {
  const { user, isAuthenticated, error, login, loginAsMockRole, clearError } =
    useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const mockMode = isMockMode();

  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [localError, setLocalError] = useState<string | null>(null);

  const state = (location.state as LocationState | null) ?? null;
  const rawFromPath =
    state?.from?.pathname && state.from.pathname !== '/login'
      ? `${state.from.pathname}${state.from.search ?? ''}`
      : null;

  const resolveLandingPath = (role: Role): string => {
    if (!rawFromPath) return getDefaultHomePath(role);
    const isAdminRoute = rawFromPath.startsWith('/admin');
    if (role === 'ADMIN' && !isAdminRoute) return getDefaultHomePath(role);
    if (role !== 'ADMIN' && isAdminRoute) return getDefaultHomePath(role);
    return rawFromPath;
  };

  if (isAuthenticated && user) {
    return <Navigate to={resolveLandingPath(user.role)} replace />;
  }

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    if (submitting) return;

    const trimmedUser = username.trim();
    if (!trimmedUser || !password) {
      setLocalError('Vui lòng nhập đầy đủ tên đăng nhập và mật khẩu.');
      return;
    }

    setLocalError(null);
    setSubmitting(true);
    try {
      const profile = await login(trimmedUser, password);
      navigate(resolveLandingPath(profile.role), { replace: true });
    } catch {
      // Loi da duoc authStore chuan hoa thanh ApiProblemDetail
    } finally {
      setSubmitting(false);
    }
  };

  const handleQuickRoleLogin = async (role: Role) => {
    if (submitting) return;
    setLocalError(null);
    setSubmitting(true);
    try {
      const profile = await loginAsMockRole(role);
      navigate(getDefaultHomePath(profile.role), { replace: true });
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <main className="flex min-h-screen flex-col items-center justify-center bg-[var(--color-bg)] px-4 py-10">
      <div className="w-full max-w-md space-y-5">
        {/* Header thuong hieu hoc thuat */}
        <div className="text-center">
          <div className="mx-auto mb-3 inline-flex h-12 w-12 items-center justify-center rounded-xl bg-[var(--color-primary)] text-white shadow-sm">
            <GraduationCap size={26} aria-hidden="true" />
          </div>
          <h1 className="text-2xl font-semibold tracking-tight text-[var(--color-text)]">
            LANClass
          </h1>
          <p className="mt-1 text-sm text-[var(--color-text-muted)]">
            Hệ thống nộp bài tập trực tuyến qua mạng LAN
          </p>
          <div className="mt-3 inline-flex items-center gap-1.5 rounded-full border border-[var(--color-border)] bg-[var(--color-surface)] px-3 py-1 text-xs font-medium text-[var(--color-primary)]">
            <Network size={14} aria-hidden="true" />
            <span>{mockMode ? 'Chế độ dữ liệu mẫu (Mock)' : 'Kết nối LAN · HTTP/1.1'}</span>
          </div>
        </div>

        {/* The form dang nhap */}
        <section className="rounded-xl border border-[var(--color-border)] bg-[var(--color-surface)] p-6 shadow-sm">
          <h2 className="text-base font-semibold text-[var(--color-text)]">
            Đăng nhập tài khoản
          </h2>
          <p className="mt-1 text-xs text-[var(--color-text-muted)]">
            Sử dụng tài khoản nội bộ do quản trị viên hoặc giảng viên cung cấp.
          </p>

          {(localError || error) && (
            <div className="mt-4">
              <ErrorPanel
                compact
                error={
                  localError
                    ? {
                        status: 400,
                        code: 'VALIDATION_ERROR',
                        title: 'Thiếu thông tin đăng nhập',
                        detail: localError,
                        timestamp: new Date().toISOString(),
                      }
                    : error
                }
                onDismiss={() => {
                  setLocalError(null);
                  clearError();
                }}
              />
            </div>
          )}

          <form onSubmit={(e) => void handleSubmit(e)} className="mt-5 space-y-4" noValidate>
            <div>
              <label
                htmlFor="login-username"
                className="mb-1.5 block text-sm font-medium text-[var(--color-text)]"
              >
                Tên đăng nhập
              </label>
              <div className="relative">
                <User
                  size={16}
                  className="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-[var(--color-icon)]"
                  aria-hidden="true"
                />
                <input
                  id="login-username"
                  name="username"
                  type="text"
                  autoComplete="username"
                  placeholder="Ví dụ: sv220001, gv.nguyen, admin"
                  value={username}
                  disabled={submitting}
                  onChange={(e) => {
                    setUsername(e.target.value);
                    if (localError) setLocalError(null);
                  }}
                  className="h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white pr-3 pl-9 text-sm text-[var(--color-text)] outline-none transition-colors placeholder:text-slate-400 focus:border-[var(--color-primary)] focus:ring-2 focus:ring-[var(--color-primary-soft)] disabled:bg-slate-50"
                />
              </div>
            </div>

            <div>
              <label
                htmlFor="login-password"
                className="mb-1.5 block text-sm font-medium text-[var(--color-text)]"
              >
                Mật khẩu
              </label>
              <div className="relative">
                <Lock
                  size={16}
                  className="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-[var(--color-icon)]"
                  aria-hidden="true"
                />
                <input
                  id="login-password"
                  name="password"
                  type={showPassword ? 'text' : 'password'}
                  autoComplete="current-password"
                  placeholder="Nhập mật khẩu"
                  value={password}
                  disabled={submitting}
                  onChange={(e) => {
                    setPassword(e.target.value);
                    if (localError) setLocalError(null);
                  }}
                  className="h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white pr-10 pl-9 text-sm text-[var(--color-text)] outline-none transition-colors placeholder:text-slate-400 focus:border-[var(--color-primary)] focus:ring-2 focus:ring-[var(--color-primary-soft)] disabled:bg-slate-50"
                />
                <button
                  type="button"
                  onClick={() => setShowPassword((prev) => !prev)}
                  aria-label={showPassword ? 'Ẩn ký tự' : 'Hiện ký tự'}
                  className="absolute top-1/2 right-2 -translate-y-1/2 rounded-md p-1.5 text-slate-500 hover:bg-slate-100 hover:text-slate-800"
                >
                  {showPassword ? (
                    <EyeOff size={16} aria-hidden="true" />
                  ) : (
                    <Eye size={16} aria-hidden="true" />
                  )}
                </button>
              </div>
            </div>

            <button
              type="submit"
              disabled={submitting}
              className="inline-flex h-10 w-full items-center justify-center gap-2 rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white transition-colors hover:bg-[var(--color-primary-hover)] disabled:cursor-not-allowed disabled:opacity-60"
            >
              <LogIn size={16} aria-hidden="true" />
              {submitting ? 'Đang xác thực…' : 'Đăng nhập'}
            </button>
          </form>

          {/* Khoi dang nhap nhanh trong Mock Mode de nhom test 3 vai tro nhanh */}
          {mockMode && (
            <div className="mt-5 border-t border-[var(--color-border)] pt-4">
              <p className="text-xs font-medium text-[var(--color-text-muted)]">
                Đăng nhập nhanh (Chế độ Mock GĐ 1):
              </p>
              <div className="mt-2.5 grid grid-cols-3 gap-2">
                {DEMO_ACCOUNTS.map((acc) => (
                  <button
                    key={acc.role}
                    type="button"
                    disabled={submitting}
                    onClick={() => void handleQuickRoleLogin(acc.role)}
                    className="flex flex-col items-center rounded-lg border border-[var(--color-border)] bg-[var(--color-bg)] px-2 py-2 text-center transition-colors hover:border-[var(--color-primary)] hover:bg-[var(--color-primary-soft)] disabled:opacity-50"
                  >
                    <span className="text-xs font-semibold text-[var(--color-primary)]">
                      {acc.label}
                    </span>
                    <span className="font-mono-code mt-0.5 text-[11px] text-[var(--color-text-muted)]">
                      {acc.username}
                    </span>
                  </button>
                ))}
              </div>
              <p className="mt-2 text-[11px] text-[var(--color-text-muted)]">
                Mật khẩu mẫu: <code className="font-mono-code">Demo@123</code> (hoặc{' '}
                <code className="font-mono-code">Student@123</code>,{' '}
                <code className="font-mono-code">Teacher@123</code>,{' '}
                <code className="font-mono-code">Admin@123</code> — nhập sai 5 lần
                để test khóa 423).
              </p>
            </div>
          )}
        </section>

        <p className="text-center text-xs text-[var(--color-text-muted)]">
          Chạy hoàn toàn nội bộ mạng LAN · Không cần Internet
        </p>
      </div>
    </main>
  );
}
