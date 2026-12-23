import {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ChangeEvent,
  type DragEvent,
  type FormEvent,
} from 'react';
import {
  BookOpen,
  Check,
  ChevronLeft,
  ChevronRight,
  Copy,
  FileSpreadsheet,
  FileUp,
  GraduationCap,
  KeyRound,
  Lock,
  RefreshCw,
  Search,
  Unlock,
  UserPlus,
  Users,
  X,
} from 'lucide-react';
import { parseProblemDetail, type ApiProblemDetail } from '../api/problemDetail';
import {
  adminUserApi,
  classApi,
  type AdminUserSummaryDto,
} from '../api/services';
import { ConfirmDialog } from '../components/logic/ConfirmDialog';
import { ErrorPanel } from '../components/logic/ErrorPanel';
import Dropdown from '../components/ui-kit/Dropdown';
import {
  DataTable,
  EmptyState,
  LoadingSkeleton,
  StatusBadge,
} from '../components/ui-kit';
import { useConnection } from '../features/LivePage';
import AppShell from '../layouts/AppShell';
import type { ClassSummaryDto, Role } from '../mocks';
import { useAuth } from '../stores/authStore';
import { parseXlsxFileToTsv } from '../utils/xlsxRoster';

const PAGE_SIZE = 15;

const ROLE_LABELS: Record<Role, string> = {
  ADMIN: 'Quản trị viên',
  TEACHER: 'Giảng viên',
  STUDENT: 'Sinh viên',
};

const ROLE_OPTIONS: Record<string, string> = {
  '': 'Tất cả vai trò',
  STUDENT: 'Sinh viên',
  TEACHER: 'Giảng viên',
  ADMIN: 'Quản trị viên',
};

const STATUS_OPTIONS: Record<string, string> = {
  '': 'Tất cả trạng thái',
  active: 'Hoạt động',
  locked: 'Tạm khóa',
};

interface FeedbackBanner {
  title: string;
  detail?: string;
  credential?: { username: string; password: string };
  warnings?: string[];
}

function normalizeVi(input: string): string {
  return input
    .toLowerCase()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replaceAll('đ', 'd')
    .trim();
}

export default function AdminSectionPlaceholder({
  title,
}: {
  title: string;
  description?: string;
}) {
  const { user } = useAuth();
  const connection = useConnection();

  const [accounts, setAccounts] = useState<AdminUserSummaryDto[]>([]);
  const [classes, setClasses] = useState<ClassSummaryDto[]>([]);
  const [query, setQuery] = useState('');
  const [roleFilter, setRoleFilter] = useState('');
  const [statusFilter, setStatusFilter] = useState('');
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<ApiProblemDetail | null>(null);
  const [banner, setBanner] = useState<FeedbackBanner | null>(null);
  const [copiedSecret, setCopiedSecret] = useState(false);

  // Modal + Them tai khoan le (Giang vien / Sinh vien)
  const createDialogRef = useRef<HTMLDialogElement>(null);
  const [createOpen, setCreateOpen] = useState(false);
  const [createRole, setCreateRole] = useState<'TEACHER' | 'STUDENT'>('TEACHER');
  const [createFullName, setCreateFullName] = useState('');
  const [createUsername, setCreateUsername] = useState('');
  const [createStudentCode, setCreateStudentCode] = useState('');
  const [createEmail, setCreateEmail] = useState('');
  const [createPassword, setCreatePassword] = useState('');
  const [createClassId, setCreateClassId] = useState('');
  const [createBusy, setCreateBusy] = useState(false);
  const [createError, setCreateError] = useState<ApiProblemDetail | null>(null);

  // Modal Nhap danh sach sinh vien hang loat (Excel .xlsx / CSV / TXT)
  const importDialogRef = useRef<HTMLDialogElement>(null);
  const fileInputRef = useRef<HTMLInputElement>(null);
  const [importOpen, setImportOpen] = useState(false);
  const [importText, setImportText] = useState('');
  const [importFileName, setImportFileName] = useState('');
  const [importDragActive, setImportDragActive] = useState(false);
  const [importClassId, setImportClassId] = useState('');
  const [importBusy, setImportBusy] = useState(false);
  const [importError, setImportError] = useState<ApiProblemDetail | null>(null);

  // Modal Dat lai mat khau
  const resetDialogRef = useRef<HTMLDialogElement>(null);
  const [resetTarget, setResetTarget] = useState<AdminUserSummaryDto | null>(null);
  const [resetPasswordInput, setResetPasswordInput] = useState('');
  const [resetBusy, setResetBusy] = useState(false);
  const [resetError, setResetError] = useState<ApiProblemDetail | null>(null);

  // Hop thoai Khoa / Mo khoa tai khoan
  const [statusTarget, setStatusTarget] = useState<AdminUserSummaryDto | null>(null);
  const [statusBusy, setStatusBusy] = useState(false);

  const load = useCallback(
    async (isRefresh = false) => {
      if (!user) return;
      if (isRefresh) setRefreshing(true);
      else setLoading(true);
      setError(null);
      try {
        const [userList, classList] = await Promise.all([
          adminUserApi.list(),
          classApi.list(user).catch(() => []),
        ]);
        setAccounts(userList);
        setClasses(classList);
      } catch (err) {
        setError(parseProblemDetail(err));
      } finally {
        setLoading(false);
        setRefreshing(false);
      }
    },
    [user],
  );

  useEffect(() => {
    void load(false);
  }, [load]);

  useEffect(() => {
    const d = createDialogRef.current;
    if (!d) return;
    if (createOpen && !d.open) d.showModal();
    if (!createOpen && d.open) d.close();
  }, [createOpen]);

  useEffect(() => {
    const d = importDialogRef.current;
    if (!d) return;
    if (importOpen && !d.open) d.showModal();
    if (!importOpen && d.open) d.close();
  }, [importOpen]);

  useEffect(() => {
    const d = resetDialogRef.current;
    if (!d) return;
    if (resetTarget && !d.open) d.showModal();
    if (!resetTarget && d.open) d.close();
  }, [resetTarget]);

  const activeClasses = useMemo(
    () => classes.filter((c) => c.status === 'ACTIVE'),
    [classes],
  );

  const classOptions = useMemo(() => {
    const opts: Record<string, string> = {
      '': 'Không gắn lớp (chỉ tạo tài khoản)',
    };
    for (const c of activeClasses) {
      opts[String(c.classId)] = `${c.className} (${c.joinCode})`;
    }
    return opts;
  }, [activeClasses]);

  const filtered = useMemo(() => {
    const q = normalizeVi(query);
    return accounts.filter((u) => {
      if (roleFilter && u.role !== roleFilter) return false;
      if (statusFilter === 'locked' && !u.locked) return false;
      if (statusFilter === 'active' && u.locked) return false;
      if (!q) return true;
      const hay = normalizeVi(
        `${u.fullName} ${u.username} ${u.studentCode ?? ''} ${u.email ?? ''}`,
      );
      return hay.includes(q);
    });
  }, [accounts, query, roleFilter, statusFilter]);

  if (!user) return null;

  const totalPages = Math.max(1, Math.ceil(filtered.length / PAGE_SIZE));
  const safePage = Math.min(page, totalPages - 1);
  const start = safePage * PAGE_SIZE;
  const pageRows = filtered.slice(start, start + PAGE_SIZE);

  const teacherCount = accounts.filter((a) => a.role === 'TEACHER').length;
  const studentCount = accounts.filter((a) => a.role === 'STUDENT').length;
  const lockedCount = accounts.filter((a) => a.locked).length;
  const activeAdminCount = accounts.filter(
    (a) => a.role === 'ADMIN' && !a.locked,
  ).length;

  const nonEmptyImportLines = importText
    .split(/\r?\n/)
    .map((l) => l.trim())
    .filter((l) => l.length > 0 && !l.startsWith('#')).length;

  const copyText = async (val: string) => {
    try {
      await navigator.clipboard.writeText(val);
      setCopiedSecret(true);
      setTimeout(() => setCopiedSecret(false), 2000);
    } catch {
      // Fallback tren HTTP noi bo khi trinh duyet chan clipboard
    }
  };

  const openCreateModal = () => {
    setCreateRole('TEACHER');
    setCreateFullName('');
    setCreateUsername('');
    setCreateStudentCode('');
    setCreateEmail('');
    setCreatePassword('');
    setCreateClassId('');
    setCreateError(null);
    setCreateOpen(true);
  };

  const openImportModal = () => {
    setImportText('');
    setImportFileName('');
    setImportDragActive(false);
    setImportClassId('');
    setImportError(null);
    setImportOpen(true);
  };

  const handleCreateSubmit = async (e: FormEvent) => {
    e.preventDefault();
    if (createBusy) return;
    setCreateError(null);
    setCreateBusy(true);
    try {
      const res = await adminUserApi.create({
        role: createRole,
        fullName: createFullName,
        username:
          createRole === 'TEACHER'
            ? createUsername
            : createUsername.trim() || createStudentCode,
        studentCode: createRole === 'STUDENT' ? createStudentCode : undefined,
        email: createEmail.trim() || undefined,
        password: createPassword.trim() || undefined,
        classId:
          createRole === 'STUDENT' && createClassId
            ? Number(createClassId)
            : null,
      });
      setCreateOpen(false);
      setBanner({
        title: `Đã tạo tài khoản ${ROLE_LABELS[res.user.role].toLowerCase()}: ${res.user.fullName}`,
        detail: res.enrolledToClass
          ? 'Sinh viên đã được thêm trực tiếp vào lớp học đã chọn.'
          : undefined,
        credential: {
          username: res.user.username,
          password: res.initialPassword,
        },
      });
      await load(true);
    } catch (err) {
      setCreateError(parseProblemDetail(err));
    } finally {
      setCreateBusy(false);
    }
  };

  const loadImportFile = async (file: File) => {
    const lower = file.name.toLowerCase();
    if (lower.endsWith('.xls')) {
      setImportError({
        status: 415,
        code: 'UNSUPPORTED_XLS_LEGACY',
        title: 'Định dạng .xls cũ chưa hỗ trợ',
        detail: 'Vui lòng lưu tệp Excel sang định dạng .xlsx hoặc .csv rồi chọn lại.',
        timestamp: new Date().toISOString(),
      });
      return;
    }
    try {
      const isXlsx =
        lower.endsWith('.xlsx') ||
        file.type ===
          'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet';
      const content = isXlsx
        ? await parseXlsxFileToTsv(file)
        : await file.text();
      if (!content.trim()) {
        setImportError({
          status: 400,
          code: 'EMPTY_IMPORT_FILE',
          title: 'Tệp không có dữ liệu',
          detail: `Không tìm thấy dòng danh sách sinh viên nào trong tệp "${file.name}".`,
          timestamp: new Date().toISOString(),
        });
        return;
      }
      setImportText(content);
      setImportFileName(file.name);
      setImportError(null);
    } catch (err) {
      setImportError({
        status: 400,
        code: 'FILE_READ_ERROR',
        title: 'Không đọc được tệp danh sách',
        detail:
          err instanceof Error
            ? err.message
            : 'Vui lòng chọn tệp Excel (.xlsx) hoặc tệp văn bản (.csv, .txt) hợp lệ.',
        timestamp: new Date().toISOString(),
      });
    }
  };

  const handlePickImportFile = async (e: ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    await loadImportFile(file);
  };

  const handleDropImportFile = async (e: DragEvent<HTMLDivElement>) => {
    e.preventDefault();
    setImportDragActive(false);
    if (importBusy) return;
    const file = e.dataTransfer.files?.[0];
    if (file) {
      await loadImportFile(file);
    }
  };

  const handleImportSubmit = async (e: FormEvent) => {
    e.preventDefault();
    if (importBusy) return;
    setImportError(null);
    setImportBusy(true);
    try {
      const selectedClass = importClassId
        ? activeClasses.find((c) => String(c.classId) === importClassId)
        : undefined;
      const res = await adminUserApi.importStudents(
        importText,
        importClassId ? Number(importClassId) : null,
      );
      setImportOpen(false);
      const parts = [
        `Tạo mới ${res.createdCount} tài khoản`,
        res.existingCount > 0 ? `đã có sẵn ${res.existingCount} tài khoản` : '',
        selectedClass
          ? `đã thêm ${res.enrolledToClassCount} sinh viên vào lớp "${selectedClass.className}"`
          : '',
      ].filter(Boolean);
      setBanner({
        title: `Nhập danh sách hoàn tất (${res.totalParsed} sinh viên hợp lệ)`,
        detail: `${parts.join(' · ')}. Tên đăng nhập và mật khẩu mặc định là Mã số sinh viên.`,
        warnings:
          res.invalidLines.length > 0
            ? res.invalidLines.slice(0, 5)
            : undefined,
      });
      setRoleFilter('STUDENT');
      setPage(0);
      await load(true);
    } catch (err) {
      setImportError(parseProblemDetail(err));
    } finally {
      setImportBusy(false);
    }
  };

  const handleConfirmToggleStatus = async () => {
    if (!statusTarget || statusBusy) return;
    setStatusBusy(true);
    setError(null);
    try {
      const makeActive = statusTarget.locked;
      const updated = await adminUserApi.updateStatus(
        statusTarget.userId,
        makeActive,
      );
      setAccounts((prev) =>
        prev.map((a) => (a.userId === updated.userId ? updated : a)),
      );
      setBanner({
        title: makeActive
          ? `Đã mở khóa tài khoản ${updated.fullName} (${updated.username})`
          : `Đã khóa tài khoản ${updated.fullName} (${updated.username})`,
      });
      setStatusTarget(null);
    } catch (err) {
      setError(parseProblemDetail(err));
      setStatusTarget(null);
    } finally {
      setStatusBusy(false);
    }
  };

  const handleResetPasswordSubmit = async (e: FormEvent) => {
    e.preventDefault();
    if (!resetTarget || resetBusy) return;
    setResetError(null);
    setResetBusy(true);
    try {
      const res = await adminUserApi.resetPassword(
        resetTarget.userId,
        resetPasswordInput.trim() || undefined,
      );
      setAccounts((prev) =>
        prev.map((a) => (a.userId === res.user.userId ? res.user : a)),
      );
      setResetTarget(null);
      setResetPasswordInput('');
      setBanner({
        title: `Đã đặt lại mật khẩu cho ${res.user.fullName}`,
        credential: {
          username: res.user.username,
          password: res.newPassword,
        },
      });
    } catch (err) {
      setResetError(parseProblemDetail(err));
    } finally {
      setResetBusy(false);
    }
  };

  return (
    <AppShell user={user} courses={classes} connection={connection}>
      <section className="mx-auto max-w-6xl space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h1 className="text-2xl font-semibold tracking-tight text-[var(--color-text)]">
              {title}
            </h1>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={openImportModal}
              className="inline-flex h-10 items-center gap-1.5 rounded-lg border border-[var(--color-border-strong)] bg-white px-3.5 text-sm font-medium text-[var(--color-text)] transition-colors hover:bg-[var(--color-control-hover)]"
            >
              <FileUp size={15} aria-hidden="true" />
              Nhập danh sách sinh viên
            </button>
            <button
              type="button"
              onClick={openCreateModal}
              className="inline-flex h-10 items-center gap-1.5 rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white transition-colors hover:bg-[var(--color-primary-hover)]"
            >
              <UserPlus size={15} aria-hidden="true" />
              Thêm tài khoản
            </button>
            <button
              type="button"
              disabled={loading || refreshing}
              onClick={() => void load(true)}
              aria-label="Làm mới danh sách tài khoản"
              className="inline-flex h-10 items-center gap-1.5 rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-sm font-medium text-[var(--color-text)] hover:bg-[var(--color-control-hover)] disabled:opacity-50"
            >
              <RefreshCw
                size={15}
                className={refreshing ? 'animate-spin' : ''}
                aria-hidden="true"
              />
            </button>
          </div>
        </div>

        {banner && (
          <div
            role="status"
            className="flex flex-wrap items-start justify-between gap-3 rounded-xl border border-emerald-200 bg-[var(--color-success-soft)] p-4 text-sm text-[var(--color-success-text)]"
          >
            <div className="space-y-1">
              <p className="font-semibold">{banner.title}</p>
              {banner.detail && <p className="text-xs">{banner.detail}</p>}
              {banner.credential && (
                <div className="mt-1.5 flex flex-wrap items-center gap-2 pt-0.5">
                  <span className="rounded-md border border-emerald-300 bg-white px-2.5 py-1 text-xs text-[var(--color-text)]">
                    Tên đăng nhập:{' '}
                    <code className="font-mono-code font-semibold">
                      {banner.credential.username}
                    </code>{' '}
                    · Mật khẩu:{' '}
                    <code className="font-mono-code font-semibold">
                      {banner.credential.password}
                    </code>
                  </span>
                  <button
                    type="button"
                    onClick={() =>
                      void copyText(
                        `${banner.credential!.username} / ${banner.credential!.password}`,
                      )
                    }
                    className="inline-flex h-7 items-center gap-1 rounded-md border border-emerald-300 bg-white px-2.5 text-xs font-medium text-[var(--color-text)] hover:bg-slate-50"
                  >
                    {copiedSecret ? (
                      <>
                        <Check size={13} aria-hidden="true" />
                        Đã sao chép
                      </>
                    ) : (
                      <>
                        <Copy size={13} aria-hidden="true" />
                        Sao chép
                      </>
                    )}
                  </button>
                </div>
              )}
              {banner.warnings && banner.warnings.length > 0 && (
                <ul className="mt-1 list-inside list-disc text-xs text-amber-800">
                  {banner.warnings.map((w) => (
                    <li key={w}>Bỏ qua {w}</li>
                  ))}
                </ul>
              )}
            </div>
            <button
              type="button"
              aria-label="Đóng thông báo"
              onClick={() => setBanner(null)}
              className="rounded-md p-1 hover:bg-emerald-100"
            >
              <X size={16} aria-hidden="true" />
            </button>
          </div>
        )}

        <div className="grid gap-4 sm:grid-cols-4">
          {[
            ['Tổng tài khoản', accounts.length, Users],
            ['Giảng viên', teacherCount, BookOpen],
            ['Sinh viên', studentCount, GraduationCap],
            ['Tạm khóa', lockedCount, Lock],
          ].map(([label, count, Icon]) => {
            const CardIcon = Icon as typeof Users;
            return (
              <article
                key={String(label)}
                className="rounded-xl border border-[var(--color-border)] bg-[var(--color-surface)] p-4"
              >
                <div className="flex items-center gap-2 text-xs font-medium text-[var(--color-text-muted)]">
                  <CardIcon
                    size={15}
                    className="text-[var(--color-primary)]"
                    aria-hidden="true"
                  />
                  {String(label)}
                </div>
                <p className="font-mono-code mt-2 text-xl font-semibold text-[var(--color-text)]">
                  {Number(count)}
                </p>
              </article>
            );
          })}
        </div>

        <div className="panel flex flex-wrap items-center gap-3">
          <label className="relative min-w-[240px] flex-1">
            <Search
              size={16}
              className="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-[var(--color-icon)]"
              aria-hidden="true"
            />
            <input
              type="search"
              value={query}
              onChange={(e) => {
                setQuery(e.target.value);
                setPage(0);
              }}
              placeholder="Tìm theo họ tên, tên đăng nhập hoặc mã sinh viên…"
              aria-label="Tìm kiếm tài khoản"
              className="h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white pr-3 pl-9 text-sm text-[var(--color-text)] outline-none focus:border-[var(--color-primary)]"
            />
          </label>
          <div className="min-w-[180px]">
            <Dropdown
              label="Lọc theo vai trò"
              value={roleFilter}
              options={ROLE_OPTIONS}
              onChange={(val) => {
                setRoleFilter(val);
                setPage(0);
              }}
            />
          </div>
          <div className="min-w-[180px]">
            <Dropdown
              label="Lọc theo trạng thái"
              value={statusFilter}
              options={STATUS_OPTIONS}
              onChange={(val) => {
                setStatusFilter(val);
                setPage(0);
              }}
            />
          </div>
        </div>

        {loading ? (
          <LoadingSkeleton />
        ) : error ? (
          <ErrorPanel error={error} onRetry={() => void load(false)} />
        ) : filtered.length === 0 ? (
          <div className="panel">
            <EmptyState>Không tìm thấy tài khoản nào phù hợp.</EmptyState>
          </div>
        ) : (
          <section className="panel space-y-4">
            <DataTable
              columns={[
                'Họ và tên',
                'Tên đăng nhập',
                'Mã sinh viên',
                'Vai trò',
                'Trạng thái',
                'Thao tác',
              ]}
            >
              {pageRows.map((acc) => {
                const isSelf = acc.userId === user.userId;
                const isProtectedAdmin =
                  acc.role === 'ADMIN' && !acc.locked && activeAdminCount <= 1;
                const disableLock = !acc.locked && (isSelf || isProtectedAdmin);
                return (
                  <tr
                    key={acc.userId}
                    className="border-t border-[var(--color-border)]"
                  >
                    <td className="py-3 pr-4">
                      <strong className="text-sm font-medium text-[var(--color-text)]">
                        {acc.fullName}
                      </strong>
                      {acc.email && (
                        <small className="block text-xs text-[var(--color-text-muted)]">
                          {acc.email}
                        </small>
                      )}
                    </td>
                    <td className="py-3 pr-4">
                      <code className="font-mono-code text-xs text-[var(--color-text)]">
                        {acc.username}
                      </code>
                    </td>
                    <td className="py-3 pr-4">
                      <code className="font-mono-code text-xs text-[var(--color-text-muted)]">
                        {acc.studentCode ?? '—'}
                      </code>
                    </td>
                    <td className="py-3 pr-4 text-xs font-medium text-[var(--color-text)]">
                      {ROLE_LABELS[acc.role] ?? acc.role}
                    </td>
                    <td className="py-3 pr-4">
                      <StatusBadge tone={acc.locked ? 'red' : 'green'}>
                        {acc.locked ? 'Tạm khóa' : 'Hoạt động'}
                      </StatusBadge>
                    </td>
                    <td className="py-3">
                      <div className="flex items-center gap-1.5">
                        <button
                          type="button"
                          onClick={() => {
                            setResetError(null);
                            setResetPasswordInput('');
                            setResetTarget(acc);
                          }}
                          className="inline-flex h-8 items-center gap-1 rounded-lg border border-[var(--color-border-strong)] bg-white px-2.5 text-xs font-medium text-[var(--color-text)] hover:bg-[var(--color-control-hover)]"
                        >
                          <KeyRound size={13} aria-hidden="true" />
                          Đặt lại MK
                        </button>
                        <button
                          type="button"
                          disabled={disableLock}
                          title={
                            isSelf
                              ? 'Không thể tự khóa tài khoản đang đăng nhập'
                              : isProtectedAdmin
                                ? 'Không thể khóa quản trị viên cuối cùng'
                                : undefined
                          }
                          onClick={() => setStatusTarget(acc)}
                          className={
                            'inline-flex h-8 items-center gap-1 rounded-lg border px-2.5 text-xs font-medium disabled:opacity-40 ' +
                            (acc.locked
                              ? 'border-emerald-300 bg-emerald-50 text-emerald-800 hover:bg-emerald-100'
                              : 'border-red-200 bg-white text-[var(--color-danger)] hover:bg-red-50')
                          }
                        >
                          {acc.locked ? (
                            <>
                              <Unlock size={13} aria-hidden="true" />
                              Mở khóa
                            </>
                          ) : (
                            <>
                              <Lock size={13} aria-hidden="true" />
                              Khóa
                            </>
                          )}
                        </button>
                      </div>
                    </td>
                  </tr>
                );
              })}
            </DataTable>

            <div className="flex items-center justify-between border-t border-[var(--color-border)] pt-3">
              <button
                type="button"
                disabled={safePage <= 0}
                onClick={() => setPage((p) => Math.max(0, p - 1))}
                className="inline-flex h-9 items-center gap-1 rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-xs font-medium text-[var(--color-text)] hover:bg-[var(--color-control-hover)] disabled:opacity-45"
              >
                <ChevronLeft size={15} aria-hidden="true" />
                Trang trước
              </button>
              <span className="font-mono-code text-xs text-[var(--color-text-muted)]">
                Hiển thị {start + 1}–{Math.min(filtered.length, start + PAGE_SIZE)} /{' '}
                {filtered.length} tài khoản
              </span>
              <button
                type="button"
                disabled={safePage + 1 >= totalPages}
                onClick={() => setPage((p) => p + 1)}
                className="inline-flex h-9 items-center gap-1 rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-xs font-medium text-[var(--color-text)] hover:bg-[var(--color-control-hover)] disabled:opacity-45"
              >
                Trang sau
                <ChevronRight size={15} aria-hidden="true" />
              </button>
            </div>
          </section>
        )}
      </section>

      {/* Modal 1: Them tai khoan le (Giang vien / Sinh vien) */}
      <dialog
        ref={createDialogRef}
        onCancel={(e) => {
          e.preventDefault();
          if (!createBusy) setCreateOpen(false);
        }}
        className="m-auto w-full max-w-lg rounded-2xl border border-[var(--color-border)] bg-white p-6 text-[var(--color-text)] shadow-xl backdrop:bg-slate-900/45"
      >
        <div className="flex items-center justify-between gap-3">
          <h2 className="text-lg font-semibold">Thêm tài khoản mới</h2>
          <button
            type="button"
            disabled={createBusy}
            aria-label="Đóng hộp thoại"
            onClick={() => setCreateOpen(false)}
            className="rounded-lg p-1.5 text-slate-500 hover:bg-slate-100"
          >
            <X size={18} aria-hidden="true" />
          </button>
        </div>

        <form onSubmit={(e) => void handleCreateSubmit(e)} className="mt-4 space-y-4">
          {createError && (
            <ErrorPanel
              compact
              error={createError}
              onDismiss={() => setCreateError(null)}
            />
          )}

          <div>
            <span className="mb-1.5 block text-sm font-medium">Vai trò *</span>
            <div className="grid grid-cols-2 gap-2">
              {(
                [
                  ['TEACHER', 'Giảng viên'],
                  ['STUDENT', 'Sinh viên'],
                ] as const
              ).map(([r, label]) => (
                <button
                  key={r}
                  type="button"
                  aria-pressed={createRole === r}
                  onClick={() => setCreateRole(r)}
                  className={
                    'h-10 rounded-lg border text-sm font-medium transition-colors ' +
                    (createRole === r
                      ? 'border-[var(--color-primary)] bg-[var(--color-primary-soft)] text-[var(--color-primary)]'
                      : 'border-[var(--color-border-strong)] bg-white text-[var(--color-text-muted)] hover:bg-slate-50')
                  }
                >
                  {label}
                </button>
              ))}
            </div>
          </div>

          <label className="block">
            <span className="mb-1.5 block text-sm font-medium">Họ và tên *</span>
            <input
              type="text"
              required
              value={createFullName}
              onChange={(e) => setCreateFullName(e.target.value)}
              placeholder={
                createRole === 'TEACHER'
                  ? 'Ví dụ: TS. Lê Minh Hoàng'
                  : 'Ví dụ: Nguyễn Văn An'
              }
              className="h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-sm outline-none focus:border-[var(--color-primary)]"
            />
          </label>

          {createRole === 'STUDENT' ? (
            <label className="block">
              <span className="mb-1.5 block text-sm font-medium">
                Mã số sinh viên (dùng làm tên đăng nhập) *
              </span>
              <input
                type="text"
                required
                value={createStudentCode}
                onChange={(e) => setCreateStudentCode(e.target.value)}
                placeholder="Ví dụ: 2380609999"
                className="font-mono-code h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-sm outline-none focus:border-[var(--color-primary)]"
              />
            </label>
          ) : (
            <label className="block">
              <span className="mb-1.5 block text-sm font-medium">
                Tên đăng nhập *
              </span>
              <input
                type="text"
                required
                value={createUsername}
                onChange={(e) => setCreateUsername(e.target.value)}
                placeholder="Ví dụ: gv.hoang"
                className="font-mono-code h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-sm outline-none focus:border-[var(--color-primary)]"
              />
            </label>
          )}

          <div className="grid gap-3 sm:grid-cols-2">
            <label className="block">
              <span className="mb-1.5 block text-sm font-medium">
                Email (tùy chọn)
              </span>
              <input
                type="email"
                value={createEmail}
                onChange={(e) => setCreateEmail(e.target.value)}
                placeholder="ten@example.edu.vn"
                className="h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-sm outline-none focus:border-[var(--color-primary)]"
              />
            </label>

            <label className="block">
              <span className="mb-1.5 block text-sm font-medium">Mật khẩu</span>
              <input
                type="text"
                value={createPassword}
                onChange={(e) => setCreatePassword(e.target.value)}
                placeholder={
                  createRole === 'STUDENT'
                    ? 'Để trống = dùng MSSV'
                    : 'Để trống = Demo@123'
                }
                className="font-mono-code h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-sm outline-none focus:border-[var(--color-primary)]"
              />
            </label>
          </div>

          {createRole === 'STUDENT' && activeClasses.length > 0 && (
            <div>
              <span className="mb-1.5 block text-sm font-medium">
                Thêm vào lớp học (tùy chọn)
              </span>
              <Dropdown
                label="Chọn lớp học"
                value={createClassId}
                options={classOptions}
                onChange={setCreateClassId}
              />
            </div>
          )}

          <div className="flex items-center justify-end gap-2 border-t border-[var(--color-border)] pt-4">
            <button
              type="button"
              disabled={createBusy}
              onClick={() => setCreateOpen(false)}
              className="h-10 rounded-lg border border-[var(--color-border-strong)] bg-white px-4 text-sm font-medium hover:bg-slate-50"
            >
              Hủy
            </button>
            <button
              type="submit"
              disabled={createBusy}
              className="h-10 rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white hover:bg-[var(--color-primary-hover)] disabled:opacity-50"
            >
              {createBusy ? 'Đang tạo…' : 'Tạo tài khoản'}
            </button>
          </div>
        </form>
      </dialog>

      {/* Modal 2: Nhap danh sach sinh vien hang loat (Excel .xlsx / CSV / TXT) */}
      <dialog
        ref={importDialogRef}
        onCancel={(e) => {
          e.preventDefault();
          if (!importBusy) setImportOpen(false);
        }}
        className="m-auto w-full max-w-2xl rounded-2xl border border-[var(--color-border)] bg-white p-6 text-[var(--color-text)] shadow-xl backdrop:bg-slate-900/45"
      >
        <div className="flex items-center justify-between gap-3">
          <div>
            <h2 className="text-lg font-semibold">Nhập danh sách sinh viên</h2>
            <p className="mt-0.5 text-xs text-[var(--color-text-muted)]">
              Chọn hoặc kéo thả tệp Excel (<strong>.xlsx</strong>), <strong>.csv</strong>,{' '}
              <strong>.txt</strong> hoặc dán trực tiếp các dòng copy từ Excel.
            </p>
          </div>
          <button
            type="button"
            disabled={importBusy}
            aria-label="Đóng hộp thoại"
            onClick={() => setImportOpen(false)}
            className="rounded-lg p-1.5 text-slate-500 hover:bg-slate-100"
          >
            <X size={18} aria-hidden="true" />
          </button>
        </div>

        <form onSubmit={(e) => void handleImportSubmit(e)} className="mt-4 space-y-4">
          {importError && (
            <ErrorPanel
              compact
              error={importError}
              onDismiss={() => setImportError(null)}
            />
          )}

          <div
            onDragEnter={(e) => {
              e.preventDefault();
              if (!importBusy) setImportDragActive(true);
            }}
            onDragOver={(e) => {
              e.preventDefault();
              if (!importBusy) setImportDragActive(true);
            }}
            onDragLeave={(e) => {
              e.preventDefault();
              setImportDragActive(false);
            }}
            onDrop={(e) => void handleDropImportFile(e)}
            className={
              'flex flex-wrap items-center justify-between gap-2 rounded-xl border border-dashed px-3.5 py-2.5 transition-colors ' +
              (importDragActive
                ? 'border-[var(--color-primary)] bg-[var(--color-primary-soft)]'
                : 'border-[var(--color-border-strong)] bg-[var(--color-bg)]')
            }
          >
            <div className="flex flex-wrap items-center gap-2">
              <input
                ref={fileInputRef}
                type="file"
                accept=".xlsx,.csv,.tsv,.txt,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet,text/plain,text/csv"
                onChange={(e) => void handlePickImportFile(e)}
                className="sr-only"
              />
              <button
                type="button"
                disabled={importBusy}
                onClick={() => fileInputRef.current?.click()}
                className="inline-flex h-9 items-center gap-1.5 rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-xs font-medium hover:bg-slate-50"
              >
                <FileSpreadsheet size={14} className="text-[var(--color-primary)]" aria-hidden="true" />
                Chọn tệp (.xlsx, .csv, .txt)
              </button>
              {importFileName && (
                <span className="inline-flex items-center gap-1 rounded-md bg-white px-2.5 py-1 text-xs font-medium text-[var(--color-primary)] border border-[var(--color-border)]">
                  {importFileName}
                </span>
              )}
              {importText && (
                <button
                  type="button"
                  disabled={importBusy}
                  onClick={() => {
                    setImportText('');
                    setImportFileName('');
                  }}
                  className="h-8 rounded-lg px-2 text-xs font-medium text-[var(--color-text-muted)] hover:bg-slate-200/60"
                >
                  Xóa
                </button>
              )}
            </div>
            <span className="font-mono-code text-xs text-[var(--color-text-muted)]">
              {nonEmptyImportLines} dòng dữ liệu
            </span>
          </div>

          <label className="block">
            <span className="sr-only">Danh sách sinh viên</span>
            <textarea
              rows={9}
              required
              value={importText}
              onChange={(e) => {
                setImportText(e.target.value);
                if (importFileName) setImportFileName('');
              }}
              placeholder={
                '2380600016\tNguyễn Tấn\tAn\n2380600176\tTrần Gia\tBảo\n2380600636\tTrần Thanh\tHiệp'
              }
              className="font-mono-code w-full rounded-xl border border-[var(--color-border-strong)] bg-[var(--color-bg)] p-3 text-xs leading-relaxed outline-none focus:border-[var(--color-primary)] focus:bg-white"
            />
          </label>

          {activeClasses.length > 0 && (
            <div>
              <span className="mb-1.5 block text-sm font-medium">
                Thêm luôn vào lớp học (tùy chọn)
              </span>
              <Dropdown
                label="Chọn lớp học"
                value={importClassId}
                options={classOptions}
                onChange={setImportClassId}
              />
            </div>
          )}

          <div className="flex items-center justify-end gap-2 border-t border-[var(--color-border)] pt-4">
            <button
              type="button"
              disabled={importBusy}
              onClick={() => setImportOpen(false)}
              className="h-10 rounded-lg border border-[var(--color-border-strong)] bg-white px-4 text-sm font-medium hover:bg-slate-50"
            >
              Hủy
            </button>
            <button
              type="submit"
              disabled={importBusy || nonEmptyImportLines === 0}
              className="h-10 rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white hover:bg-[var(--color-primary-hover)] disabled:opacity-50"
            >
              {importBusy ? 'Đang nhập…' : 'Nhập danh sách'}
            </button>
          </div>
        </form>
      </dialog>

      {/* Modal 3: Dat lai mat khau */}
      <dialog
        ref={resetDialogRef}
        onCancel={(e) => {
          e.preventDefault();
          if (!resetBusy) setResetTarget(null);
        }}
        className="m-auto w-full max-w-md rounded-2xl border border-[var(--color-border)] bg-white p-6 text-[var(--color-text)] shadow-xl backdrop:bg-slate-900/45"
      >
        <div className="flex items-center justify-between gap-3">
          <h2 className="text-lg font-semibold">Đặt lại mật khẩu</h2>
          <button
            type="button"
            disabled={resetBusy}
            aria-label="Đóng hộp thoại"
            onClick={() => setResetTarget(null)}
            className="rounded-lg p-1.5 text-slate-500 hover:bg-slate-100"
          >
            <X size={18} aria-hidden="true" />
          </button>
        </div>

        {resetTarget && (
          <form
            onSubmit={(e) => void handleResetPasswordSubmit(e)}
            className="mt-4 space-y-4"
          >
            {resetError && (
              <ErrorPanel
                compact
                error={resetError}
                onDismiss={() => setResetError(null)}
              />
            )}

            <p className="text-sm text-[var(--color-text-muted)]">
              Tài khoản:{' '}
              <strong className="text-[var(--color-text)]">
                {resetTarget.fullName}
              </strong>{' '}
              (<code className="font-mono-code">{resetTarget.username}</code>)
            </p>

            <label className="block">
              <span className="mb-1.5 block text-sm font-medium">
                Mật khẩu mới
              </span>
              <input
                type="text"
                value={resetPasswordInput}
                onChange={(e) => setResetPasswordInput(e.target.value)}
                placeholder={
                  resetTarget.role === 'STUDENT' && resetTarget.studentCode
                    ? `Để trống = đặt lại về ${resetTarget.studentCode}`
                    : 'Để trống = đặt lại về Demo@123'
                }
                className="font-mono-code h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-sm outline-none focus:border-[var(--color-primary)]"
              />
            </label>

            <div className="flex items-center justify-end gap-2 border-t border-[var(--color-border)] pt-4">
              <button
                type="button"
                disabled={resetBusy}
                onClick={() => setResetTarget(null)}
                className="h-10 rounded-lg border border-[var(--color-border-strong)] bg-white px-4 text-sm font-medium hover:bg-slate-50"
              >
                Hủy
              </button>
              <button
                type="submit"
                disabled={resetBusy}
                className="h-10 rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white hover:bg-[var(--color-primary-hover)] disabled:opacity-50"
              >
                {resetBusy ? 'Đang lưu…' : 'Xác nhận đặt lại'}
              </button>
            </div>
          </form>
        )}
      </dialog>

      {/* ConfirmDialog Khoa / Mo khoa tai khoan */}
      <ConfirmDialog
        open={statusTarget !== null}
        title={
          statusTarget?.locked ? 'Mở khóa tài khoản?' : 'Khóa tài khoản này?'
        }
        description={
          statusTarget?.locked
            ? `Cho phép tài khoản ${statusTarget.fullName} (${statusTarget.username}) đăng nhập trở lại.`
            : `Tài khoản ${statusTarget?.fullName ?? ''} (${statusTarget?.username ?? ''}) sẽ bị đăng xuất ngay và tạm ngừng quyền đăng nhập.`
        }
        confirmLabel={statusTarget?.locked ? 'Mở khóa' : 'Khóa tài khoản'}
        tone={statusTarget?.locked ? 'primary' : 'danger'}
        loading={statusBusy}
        onConfirm={handleConfirmToggleStatus}
        onCancel={() => setStatusTarget(null)}
      />
    </AppShell>
  );
}
