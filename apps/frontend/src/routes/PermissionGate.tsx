import type { ReactNode } from 'react';
import { Link, Navigate, useLocation } from 'react-router-dom';
import { ErrorPanel } from '../components/logic/ErrorPanel';
import { LoadingSkeleton } from '../components/ui-kit';
import { createProblemDetail } from '../api/problemDetail';
import type { Role } from '../mocks';
import { useAuth } from '../stores/authStore';

export function getDefaultHomePath(role: Role): string {
  return role === 'ADMIN' ? '/admin/system' : '/classes';
}

export interface PermissionGateProps {
  allowedRoles?: readonly Role[];
  redirectTo?: string;
  fallback?: ReactNode;
  children: ReactNode;
}

/**
 * Bao ve tuyen duong va thanh phan theo trang thai dang nhap & vai tro RBAC (ADMIN / TEACHER / STUDENT).
 * - Chua dang nhap -> dieu huong sang /login va luu lai URL dich de quay lai sau khi login.
 * - Sai vai tro -> hien thi ErrorPanel 403 ACCESS_DENIED cung nut quay ve trang chinh cua vai tro.
 */
export function PermissionGate({
  allowedRoles,
  redirectTo = '/login',
  fallback,
  children,
}: PermissionGateProps) {
  const { user, status, isAuthenticated } = useAuth();
  const location = useLocation();

  if (status === 'loading') {
    return (
      <div className="mx-auto max-w-4xl p-6">
        <LoadingSkeleton />
      </div>
    );
  }

  if (!isAuthenticated || !user) {
    return <Navigate to={redirectTo} replace state={{ from: location }} />;
  }

  if (allowedRoles && allowedRoles.length > 0 && !allowedRoles.includes(user.role)) {
    if (fallback) {
      return <>{fallback}</>;
    }
    const home = getDefaultHomePath(user.role);
    return (
      <div className="mx-auto max-w-2xl px-4 py-12">
        <ErrorPanel
          error={createProblemDetail(
            403,
            'ACCESS_DENIED',
            `Tài khoản hiện tại (${user.role}) không có quyền truy cập đường dẫn ${location.pathname}.`,
            { instance: location.pathname },
          )}
        />
        <div className="mt-4">
          <Link
            to={home}
            className="inline-flex h-10 items-center justify-center rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white hover:bg-[var(--color-primary-hover)]"
          >
            Quay về trang chính
          </Link>
        </div>
      </div>
    );
  }

  return <>{children}</>;
}

export function RoleHomeRedirect() {
  const { user, status, isAuthenticated } = useAuth();

  if (status === 'loading') {
    return (
      <div className="mx-auto max-w-4xl p-6">
        <LoadingSkeleton />
      </div>
    );
  }

  if (!isAuthenticated || !user) {
    return <Navigate to="/login" replace />;
  }

  return <Navigate to={getDefaultHomePath(user.role)} replace />;
}
