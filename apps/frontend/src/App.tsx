import {
  BrowserRouter,
  Routes,
  Route,
  Navigate,
  useSearchParams,
  useParams,
} from 'react-router-dom';
import { mockAssignmentDetail as seed, mockUsers, type Role } from './mocks';
import AssignmentDetail from './features/assignments/AssignmentDetail';
import AppShell from './layouts/AppShell';
import { EmptyState, LoadingSkeleton } from './components/ui-kit';
import './styles/assignment.css';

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
const assignment = {
  ...seed,
  files: seed.files.map((file) => ({ ...file, ...samples[file.originalName] })),
};
const path = '/assignments/' + assignment.assignmentId;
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

function Preview() {
  const { assignmentId } = useParams();
  const [params, setParams] = useSearchParams();
  const selected = params.get('role') ?? '';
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
  function content() {
    if (role === 'ADMIN')
      return (
        <EmptyState>
          Quản trị viên quản lý tài khoản và môn học. Chọn vai trò sinh viên
          hoặc giảng viên để xem bài tập.
        </EmptyState>
      );
    if (assignmentId !== String(assignment.assignmentId))
      return (
        <EmptyState>
          404 · Không tìm thấy bài tập. <a href={path}>Xem bài mẫu</a>
        </EmptyState>
      );
    if (scenario === 'loading' || scenario === 'connecting')
      return <LoadingSkeleton />;
    if (scenario === 'empty')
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
    return (
      <AssignmentDetail
        key={role + scenario}
        student={role === 'STUDENT'}
        submitted={scenario !== 'new'}
        assignment={
          scenario === 'locked' ? { ...assignment, isLocked: true } : assignment
        }
      />
    );
  }
  return (
    <AppShell user={mockUsers[role]} connection={connection}>
      <div className="preview">
        <label>
          Vai trò mẫu{' '}
          <select
            value={role}
            onChange={(e) => setParams({ role: e.target.value })}
          >
            {Object.entries(roles).map(([id, label]) => (
              <option key={id} value={id}>
                {label}
              </option>
            ))}
          </select>
        </label>
        {role !== 'ADMIN' && (
          <label>
            Tình huống{' '}
            <select
              value={scenario}
              onChange={(e) => setParams({ role, state: e.target.value })}
            >
              {Object.entries(scenarios)
                .filter(([id]) => role === 'STUDENT' || id !== 'new')
                .map(([id, label]) => (
                  <option key={id} value={id}>
                    {label}
                  </option>
                ))}
            </select>
          </label>
        )}
      </div>
      {content()}
    </AppShell>
  );
}
export default function App() {
  if (import.meta.env.VITE_USE_MOCK === 'false')
    return (
      <EmptyState>
        Trang mẫu cần VITE_USE_MOCK=true. Chưa kết nối API.
      </EmptyState>
    );
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/" element={<Navigate replace to={path} />} />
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
