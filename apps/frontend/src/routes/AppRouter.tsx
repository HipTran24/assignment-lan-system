import { BrowserRouter, Link, Route, Routes } from 'react-router-dom';
import { isMockMode } from '../api/client';
import { EmptyState } from '../components/ui-kit';
import SystemStatusPage from '../features/admin/SystemStatusPage';
import LoginPage from '../features/auth/LoginPage';
import ClassesPage from '../features/classes/ClassesPage';
import LiveSubmissions from '../features/submissions/LiveSubmissions';
import AdminSectionPlaceholder from './AdminSectionPlaceholder';
import AssignmentDetailRoute from './AssignmentDetailRoute';
import AssignmentsListRoute from './AssignmentsListRoute';
import ClassDetailRoute from './ClassDetailRoute';
import { PermissionGate, RoleHomeRedirect } from './PermissionGate';

function NotFoundPage() {
  return (
    <main className="mx-auto max-w-xl px-4 py-16 text-center">
      <div className="panel space-y-3">
        <EmptyState>404 · Không tìm thấy trang bạn yêu cầu.</EmptyState>
        <Link
          to="/"
          className="inline-flex h-10 items-center justify-center rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white hover:bg-[var(--color-primary-hover)]"
        >
          Quay về trang chính
        </Link>
      </div>
    </main>
  );
}

/**
 * Router chinh duy nhat cua ung dung (khong long hai BrowserRouter theo docs/UI_GUIDE.md).
 * Ho tro tron tru luong: /login -> /classes -> /classes/:classId -> /assignments/:assignmentId
 * va /admin/system voi kiem soat phan quyen PermissionGate.
 */
export function AppRouter() {
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/" element={<RoleHomeRedirect />} />
        <Route path="/login" element={<LoginPage />} />

        <Route
          path="/classes"
          element={
            <PermissionGate allowedRoles={['ADMIN', 'TEACHER', 'STUDENT']}>
              <ClassesPage />
            </PermissionGate>
          }
        />
        <Route
          path="/classes/:classId"
          element={
            <PermissionGate allowedRoles={['ADMIN', 'TEACHER', 'STUDENT']}>
              <ClassDetailRoute />
            </PermissionGate>
          }
        />

        <Route
          path="/assignments"
          element={
            <PermissionGate allowedRoles={['TEACHER', 'STUDENT']}>
              <AssignmentsListRoute />
            </PermissionGate>
          }
        />
        <Route
          path="/assignments/:assignmentId"
          element={
            <PermissionGate allowedRoles={['TEACHER', 'STUDENT']}>
              <AssignmentDetailRoute />
            </PermissionGate>
          }
        />
        <Route
          path="/assignments/:assignmentId/submissions"
          element={
            <PermissionGate allowedRoles={['TEACHER']}>
              {isMockMode() ? (
                <main className="mx-auto max-w-2xl px-4 py-12">
                  <div className="panel space-y-3 text-center">
                    <EmptyState>
                      Màn hình chấm điểm cả lớp chạy với Live API (đặt{' '}
                      <code className="font-mono-code">VITE_USE_MOCK=false</code>).
                    </EmptyState>
                    <Link
                      to="/classes"
                      className="inline-flex h-10 items-center justify-center rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white"
                    >
                      Quay về danh sách lớp
                    </Link>
                  </div>
                </main>
              ) : (
                <LiveSubmissions />
              )}
            </PermissionGate>
          }
        />

        <Route
          path="/admin/system"
          element={
            <PermissionGate allowedRoles={['ADMIN']}>
              <SystemStatusPage />
            </PermissionGate>
          }
        />
        <Route
          path="/admin/logs"
          element={
            <PermissionGate allowedRoles={['ADMIN']}>
              <AdminSectionPlaceholder
                title="Nhật ký hoạt động (AuditLogs)"
                description="Tra cứu nhật ký bảo mật và thao tác người dùng trong mạng LAN."
              />
            </PermissionGate>
          }
        />
        <Route
          path="/admin/users"
          element={
            <PermissionGate allowedRoles={['ADMIN']}>
              <AdminSectionPlaceholder
                title="Quản lý tài khoản"
                description="Tạo, khóa/mở khóa và đặt lại mật khẩu tài khoản nội bộ."
              />
            </PermissionGate>
          }
        />
        <Route
          path="/admin/subjects"
          element={
            <PermissionGate allowedRoles={['ADMIN']}>
              <AdminSectionPlaceholder
                title="Danh mục môn học"
                description="Chuẩn hóa tên môn học và gộp các môn trùng lặp."
              />
            </PermissionGate>
          }
        />

        <Route path="*" element={<NotFoundPage />} />
      </Routes>
    </BrowserRouter>
  );
}

export default AppRouter;
