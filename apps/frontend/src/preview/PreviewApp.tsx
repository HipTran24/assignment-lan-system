import Admin from './admin/Admin';
import { useNavigate } from 'react-router-dom';
import PreviewSubmissions from './PreviewSubmissions';
import { useState, type ReactNode } from 'react';
import { SlidersHorizontal, X } from 'lucide-react';
import Dropdown from '../components/ui-kit/Dropdown';
import {
  BrowserRouter,
  useLocation,
  Routes,
  Route,
  Navigate,
  useSearchParams,
  useParams,
} from 'react-router-dom';
import { mockAssignmentDetail as seed, mockUsers, type Role } from '../mocks';
import PreviewAssignment from './PreviewAssignment';
import AppShell from '../layouts/AppShell';
import { EmptyState, LoadingSkeleton } from '../components/ui-kit';
import PreviewClass from './PreviewClass';
import Lists from './Lists';
import { assignments, courses } from './catalog';

// Local teaching files replace the unavailable API downloads in mock mode only.
const samples: Record<
  string,
  Pick<(typeof seed.files)[number], 'sizeBytes' | 'sha256' | 'downloadUrl'>
> = {
  'De_bai_TH03_Socket_HTTP.pdf': {
    sizeBytes: 53170,
    sha256: 'fb311642ff18fbcb407c8ea14d7daca201d8f251cf25a6a7beec6090194a2554',
    downloadUrl: '/samples/De_bai_TH03_Socket_HTTP.pdf',
  },
  'Huong_dan_NetworkProbeCli.md': {
    sizeBytes: 274,
    sha256: '882e512c41c6e6bf529e524ad6c603496baff17680e8fa8d260dc2825d574c80',
    downloadUrl: '/samples/Huong_dan_NetworkProbeCli.md',
  },
};
const original = {
  ...seed,
  files: seed.files.map((file) => ({ ...file, ...samples[file.originalName] })),
};
const path = '/assignments/' + seed.assignmentId;
const roles = {
  STUDENT: 'Sinh viên',
  TEACHER: 'Giảng viên',
  ADMIN: 'Quản trị viên',
};
const scenarios = {
  normal: 'Bình thường',
  connecting: 'Đang kết nối',
  offline: 'Mất kết nối',
  loading: 'Đang tải',
  empty: 'Chưa có bài tập',
  error: 'Lỗi tải bài',
  locked: 'Đã khóa',
  new: 'Chưa nộp',
};
type Scenario = keyof typeof scenarios;

export function PreviewTools({ children }: { children: ReactNode }) {
  const [open, setOpen] = useState(false);
  return (
    <div
      className="tools"
      onKeyDown={(e) => {
        if (e.key === 'Escape') setOpen(false);
      }}
    >
      <button
        className="toggle"
        aria-expanded={open}
        aria-label="Công cụ kiểm thử"
        title="Công cụ kiểm thử"
        onClick={() => setOpen(!open)}
      >
        {open ? <X /> : <SlidersHorizontal />}
      </button>
      {open && (
        <div className="panel preview">
          <strong>Công cụ kiểm thử</strong>
          {children}
        </div>
      )}
    </div>
  );
}

function Preview() {
  const { pathname } = useLocation();
  const grading = pathname.endsWith('/submissions');
  const { assignmentId, classId } = useParams();
  const [params, setParams] = useSearchParams();
  const navigate = useNavigate();
  const adminPage = pathname.startsWith('/admin/');
  const selected = adminPage ? 'ADMIN' : (params.get('role') ?? '');
  const role: Role =
    selected === 'TEACHER' || selected === 'ADMIN' ? selected : 'STUDENT';
  const state = params.get('state') ?? '';
  const scenario: Scenario = Object.prototype.hasOwnProperty.call(
    scenarios,
    state,
  )
    ? (state as Scenario)
    : 'normal';
  const reset = () => setParams({ role });
  const connection =
    scenario === 'offline' || scenario === 'connecting' ? scenario : 'normal';
  if (role === 'ADMIN' && !adminPage)
    return <Navigate replace to="/admin/users" />;
  function content() {
    if (grading && role !== 'TEACHER')
      return (
        <div className="panel" role="alert">
          403 · Chỉ giảng viên phụ trách lớp được xem bài nộp.
        </div>
      );
    if (role === 'ADMIN') return <Admin state={state} reset={reset} />;
    if (classId)
      return (
        <PreviewClass
          key={classId + role}
          id={Number(classId)}
          teacher={role === 'TEACHER'}
          state={state}
          retry={reset}
        />
      );
    if (!assignmentId)
      return (
        <Lists classes={pathname === '/classes'} student={role === 'STUDENT'} />
      );
    const assignment =
      assignmentId === String(seed.assignmentId)
        ? original
        : assignments.find((a) => String(a.assignmentId) === assignmentId);
    if (!assignment)
      return (
        <EmptyState>
          404 · Không tìm thấy bài tập. <a href={path}>Xem bài mẫu</a>
        </EmptyState>
      );
    if (scenario === 'loading' || scenario === 'connecting')
      return <LoadingSkeleton />;
    if (grading && assignment.classId !== courses[0].classId)
      return (
        <div className="panel" role="alert">
          403 · Bạn không phụ trách lớp này.
        </div>
      );
    if (!grading && scenario === 'empty')
      return <EmptyState>Chưa có bài tập trong lớp.</EmptyState>;
    if (scenario === 'error' || scenario === 'offline')
      return (
        <div role="alert" className="panel">
          <p>
            {scenario === 'offline'
              ? 'LAN_OFFLINE · Mất kết nối máy chủ.'
              : 'HTTP 503 · Không tải được bài tập.'}
          </p>
          <button className="primary mt-3" onClick={reset}>
            Thử lại
          </button>
        </div>
      );
    return grading ? (
      <PreviewSubmissions
        key={assignmentId + scenario}
        assignment={assignment}
        empty={scenario === 'empty'}
      />
    ) : (
      <PreviewAssignment
        key={role + scenario + assignmentId}
        student={role === 'STUDENT'}
        submitted={scenario !== 'new'}
        assignment={
          scenario === 'locked' ? { ...assignment, isLocked: true } : assignment
        }
      />
    );
  }
  return (
    <AppShell
      courses={role === 'STUDENT' ? courses : courses.slice(0, 1)}
      current={assignments.find((a) => String(a.assignmentId) === assignmentId)}
      roleQuery={'?role=' + role}
      user={mockUsers[role]}
      connection={connection}
    >
      <PreviewTools>
        <div>
          Vai trò mẫu
          <Dropdown
            label="Vai trò mẫu"
            value={role}
            options={roles}
            onChange={(role) =>
              adminPage && role !== 'ADMIN'
                ? navigate('/classes?role=' + role)
                : setParams({ role })
            }
          />
        </div>
        {adminPage && (
          <div>
            Tình huống
            <Dropdown
              label="Tình huống"
              value={state || 'normal'}
              options={{
                normal: 'Bình thường',
                loading: 'Đang tải',
                empty: 'Không có dữ liệu',
                error: 'Lỗi tải dữ liệu',
                offline: 'Mất kết nối',
              }}
              onChange={(state) => setParams({ state })}
            />
          </div>
        )}
        {(assignmentId || classId) && role !== 'ADMIN' && (
          <div>
            Tình huống
            <Dropdown
              label="Tình huống"
              value={classId ? state || 'normal' : scenario}
              options={Object.fromEntries(
                Object.entries(
                  classId
                    ? {
                        ...scenarios,
                        archived: 'Đã lưu trữ',
                        forbidden: 'Không có quyền',
                      }
                    : scenarios,
                ).filter(([id]) =>
                  grading
                    ? !['new', 'locked'].includes(id)
                    : classId
                      ? !['new', 'locked'].includes(id)
                      : role === 'STUDENT' || id !== 'new',
                ),
              )}
              onChange={(state) => setParams({ role, state })}
            />
          </div>
        )}
      </PreviewTools>
      {content()}
    </AppShell>
  );
}
export default function PreviewApp() {
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/" element={<Navigate replace to="/classes" />} />
        <Route path="/admin" element={<Navigate replace to="/admin/users" />} />
        <Route path="/admin/:page" element={<Preview />} />
        <Route path="/assignments" element={<Preview />} />
        <Route path="/classes/:classId" element={<Preview />} />
        <Route path="/classes" element={<Preview />} />
        <Route
          path="/assignments/:assignmentId/submissions"
          element={<Preview />}
        />
        <Route path="/assignments/:assignmentId" element={<Preview />} />
        <Route
          path="*"
          element={
            <EmptyState>
              Trang này chưa có trong bản mẫu.{' '}
              <a href={path}>Quay lại bài tập</a>
            </EmptyState>
          }
        />
      </Routes>
    </BrowserRouter>
  );
}
