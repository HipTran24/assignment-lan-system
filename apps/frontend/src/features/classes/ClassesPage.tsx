import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import {
  Archive,
  ArrowRight,
  BookOpen,
  Check,
  Copy,
  KeyRound,
  LogOut,
  Plus,
  Search,
  Users,
  X,
} from 'lucide-react';
import { isMockMode } from '../../api/client';
import { parseProblemDetail, type ApiProblemDetail } from '../../api/problemDetail';
import { classApi, subjectApi } from '../../api/services';
import { ConfirmDialog } from '../../components/logic/ConfirmDialog';
import { ErrorPanel } from '../../components/logic/ErrorPanel';
import {
  EmptyState,
  LoadingSkeleton,
  StatusBadge,
} from '../../components/ui-kit';
import AppShell from '../../layouts/AppShell';
import type { ClassSummaryDto, SubjectDto } from '../../mocks';
import { useAuth } from '../../stores/authStore';
import { useConnection } from '../LivePage';

function normalizeVietnamese(input: string): string {
  return input
    .toLowerCase()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replaceAll('đ', 'd')
    .trim();
}

export default function ClassesPage() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const connection = useConnection();

  const [classes, setClasses] = useState<ClassSummaryDto[]>([]);
  const [subjects, setSubjects] = useState<SubjectDto[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<ApiProblemDetail | null>(null);

  const [query, setQuery] = useState('');
  const [statusFilter, setStatusFilter] = useState<'ALL' | 'ACTIVE' | 'ARCHIVED'>('ALL');
  const [copiedId, setCopiedId] = useState<number | null>(null);

  // Modal Tao lop (TEACHER)
  const createDialogRef = useRef<HTMLDialogElement>(null);
  const [createOpen, setCreateOpen] = useState(false);
  const [className, setClassName] = useState('');
  const [subjectMode, setSubjectMode] = useState<'existing' | 'new'>('existing');
  const [subjectId, setSubjectId] = useState<string>('');
  const [newSubjectName, setNewSubjectName] = useState('');
  const [description, setDescription] = useState('');
  const [createBusy, setCreateBusy] = useState(false);
  const [createError, setCreateError] = useState<ApiProblemDetail | null>(null);

  // Modal Tham gia lop bang JoinCode (STUDENT)
  const joinDialogRef = useRef<HTMLDialogElement>(null);
  const [joinOpen, setJoinOpen] = useState(false);
  const [joinCode, setJoinCode] = useState('');
  const [joinBusy, setJoinBusy] = useState(false);
  const [joinError, setJoinError] = useState<ApiProblemDetail | null>(null);

  // Hop thoai xac nhan luu tru lop (TEACHER / ADMIN)
  const [archiveTarget, setArchiveTarget] = useState<ClassSummaryDto | null>(null);
  const [archiveBusy, setArchiveBusy] = useState(false);

  // Hop thoai xac nhan dang xuat
  const [logoutOpen, setLogoutOpen] = useState(false);
  const [logoutBusy, setLogoutBusy] = useState(false);

  const loadData = useCallback(async () => {
    if (!user) return;
    setLoading(true);
    setError(null);
    try {
      const [classList, subjectList] = await Promise.all([
        classApi.list(user),
        user.role === 'TEACHER' || user.role === 'ADMIN'
          ? subjectApi.list().catch(() => [])
          : Promise.resolve([]),
      ]);
      setClasses(classList);
      setSubjects(subjectList);
      if (subjectList.length > 0 && !subjectId) {
        setSubjectId(String(subjectList[0].subjectId));
      }
    } catch (err) {
      setError(parseProblemDetail(err));
    } finally {
      setLoading(false);
    }
  }, [user, subjectId]);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  useEffect(() => {
    const d = createDialogRef.current;
    if (!d) return;
    if (createOpen && !d.open) d.showModal();
    if (!createOpen && d.open) d.close();
  }, [createOpen]);

  useEffect(() => {
    const d = joinDialogRef.current;
    if (!d) return;
    if (joinOpen && !d.open) d.showModal();
    if (!joinOpen && d.open) d.close();
  }, [joinOpen]);

  const filteredClasses = useMemo(() => {
    const normQuery = normalizeVietnamese(query);
    return classes.filter((c) => {
      if (statusFilter !== 'ALL' && c.status !== statusFilter) return false;
      if (!normQuery) return true;
      const haystack = normalizeVietnamese(
        `${c.className} ${c.subjectName} ${c.teacherName} ${c.joinCode}`,
      );
      return haystack.includes(normQuery);
    });
  }, [classes, query, statusFilter]);

  if (!user) return null;

  const isTeacher = user.role === 'TEACHER';
  const isStudent = user.role === 'STUDENT';

  const handleCopyCode = async (cls: ClassSummaryDto) => {
    try {
      await navigator.clipboard.writeText(cls.joinCode);
      setCopiedId(cls.classId);
      setTimeout(() => setCopiedId((curr) => (curr === cls.classId ? null : curr)), 2000);
    } catch {
      // Fallback neu trinh duyet HTTP LAN khong cho phep clipboard
    }
  };

  const handleCreateClass = async (e: FormEvent) => {
    e.preventDefault();
    if (createBusy) return;
    setCreateError(null);
    setCreateBusy(true);
    try {
      const created = await classApi.create(user, {
        className,
        subjectId: subjectMode === 'existing' ? Number(subjectId) : undefined,
        newSubjectName: subjectMode === 'new' ? newSubjectName : undefined,
        description: description.trim() || undefined,
      });
      setClasses((prev) => [created, ...prev]);
      setClassName('');
      setNewSubjectName('');
      setDescription('');
      setCreateOpen(false);
    } catch (err) {
      setCreateError(parseProblemDetail(err));
    } finally {
      setCreateBusy(false);
    }
  };

  const handleJoinClass = async (e: FormEvent) => {
    e.preventDefault();
    if (joinBusy) return;
    setJoinError(null);
    setJoinBusy(true);
    try {
      const joined = await classApi.join(user, joinCode);
      setClasses((prev) => {
        const exists = prev.some((c) => c.classId === joined.classId);
        return exists
          ? prev.map((c) => (c.classId === joined.classId ? joined : c))
          : [joined, ...prev];
      });
      setJoinCode('');
      setJoinOpen(false);
    } catch (err) {
      setJoinError(parseProblemDetail(err));
    } finally {
      setJoinBusy(false);
    }
  };

  const handleConfirmArchive = async () => {
    if (!archiveTarget) return;
    setArchiveBusy(true);
    setError(null);
    try {
      const updated = await classApi.archive(user, archiveTarget.classId);
      setClasses((prev) =>
        prev.map((c) => (c.classId === updated.classId ? updated : c)),
      );
      setArchiveTarget(null);
    } catch (err) {
      setError(parseProblemDetail(err));
      setArchiveTarget(null);
    } finally {
      setArchiveBusy(false);
    }
  };

  const handleConfirmLogout = async () => {
    setLogoutBusy(true);
    try {
      await logout();
      navigate('/login', { replace: true });
    } finally {
      setLogoutBusy(false);
      setLogoutOpen(false);
    }
  };

  return (
    <AppShell user={user} courses={classes} connection={connection}>
      <section className="mx-auto max-w-6xl space-y-5">
        {/* Tieu de va nut hanh dong theo vai tro */}
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h1 className="text-2xl font-semibold tracking-tight text-[var(--color-text)]">
              {isStudent
                ? 'Lớp học của tôi'
                : isTeacher
                  ? 'Lớp học phụ trách'
                  : 'Danh sách lớp học'}
            </h1>
            <p className="mt-1 text-sm text-[var(--color-text-muted)]">
              {isStudent
                ? 'Chọn lớp để xem bài tập, tải tệp đề và theo dõi lịch sử nộp bài.'
                : isTeacher
                  ? 'Quản lý các lớp đang giảng dạy, tạo lớp mới và chia sẻ mã tham gia (JoinCode).'
                  : 'Theo dõi toàn bộ lớp học đang hoạt động trong mạng LAN.'}
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            {isTeacher && (
              <button
                type="button"
                onClick={() => {
                  setCreateError(null);
                  setCreateOpen(true);
                }}
                className="inline-flex h-10 items-center gap-2 rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white transition-colors hover:bg-[var(--color-primary-hover)]"
              >
                <Plus size={16} aria-hidden="true" />
                Tạo lớp học
              </button>
            )}

            {isStudent && (
              <button
                type="button"
                onClick={() => {
                  setJoinError(null);
                  setJoinOpen(true);
                }}
                className="inline-flex h-10 items-center gap-2 rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white transition-colors hover:bg-[var(--color-primary-hover)]"
              >
                <KeyRound size={16} aria-hidden="true" />
                Tham gia lớp
              </button>
            )}

            <button
              type="button"
              onClick={() => setLogoutOpen(true)}
              className="inline-flex h-10 items-center gap-1.5 rounded-lg border border-[var(--color-border-strong)] bg-white px-3.5 text-sm font-medium text-[var(--color-text)] transition-colors hover:bg-[var(--color-control-hover)]"
            >
              <LogOut size={15} aria-hidden="true" />
              Đăng xuất
            </button>
          </div>
        </div>

        {/* Thanh tim kiem va loc trang thai */}
        <div className="flex flex-wrap items-center gap-3">
          <label className="relative min-w-[240px] flex-1">
            <Search
              size={16}
              className="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-[var(--color-icon)]"
              aria-hidden="true"
            />
            <input
              type="search"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Tìm theo tên lớp, môn học, giảng viên…"
              aria-label="Tìm kiếm lớp học"
              className="h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white pr-3 pl-9 text-sm text-[var(--color-text)] outline-none focus:border-[var(--color-primary)] focus:ring-2 focus:ring-[var(--color-primary-soft)]"
            />
          </label>

          <div className="inline-flex rounded-lg border border-[var(--color-border)] bg-white p-1">
            {(
              [
                ['ALL', 'Tất cả'],
                ['ACTIVE', 'Đang mở'],
                ['ARCHIVED', 'Lưu trữ'],
              ] as const
            ).map(([key, label]) => (
              <button
                key={key}
                type="button"
                onClick={() => setStatusFilter(key)}
                className={`h-8 rounded-md px-3 text-xs font-medium transition-colors ${
                  statusFilter === key
                    ? 'bg-[var(--color-primary)] text-white'
                    : 'text-[var(--color-text-muted)] hover:text-[var(--color-text)]'
                }`}
              >
                {label}
              </button>
            ))}
          </div>
        </div>

        {/* 3 trang thai: Loading / Error / Empty / Data */}
        {loading ? (
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
            <LoadingSkeleton />
            <LoadingSkeleton />
            <LoadingSkeleton />
          </div>
        ) : error ? (
          <ErrorPanel error={error} onRetry={() => void loadData()} />
        ) : filteredClasses.length === 0 ? (
          <div className="panel">
            <EmptyState>
              {classes.length === 0
                ? isStudent
                  ? 'Bạn chưa tham gia lớp học nào. Nhấn "Tham gia lớp" và nhập mã JoinCode do giảng viên cung cấp.'
                  : 'Chưa có lớp học nào. Nhấn "Tạo lớp học" để bắt đầu.'
                : 'Không tìm thấy lớp học phù hợp với từ khóa tìm kiếm.'}
            </EmptyState>
          </div>
        ) : (
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
            {filteredClasses.map((cls) => (
              <article
                key={cls.classId}
                className="flex flex-col justify-between rounded-xl border border-[var(--color-border)] bg-[var(--color-surface)] p-5 shadow-xs transition-colors hover:border-[var(--color-primary)]"
              >
                <div>
                  <div className="flex items-start justify-between gap-2">
                    <span className="inline-flex h-10 w-10 items-center justify-center rounded-lg bg-[var(--color-primary-soft)] text-[var(--color-primary)]">
                      <BookOpen size={20} aria-hidden="true" />
                    </span>
                    <StatusBadge
                      tone={cls.status === 'ACTIVE' ? 'green' : 'amber'}
                    >
                      {cls.status === 'ACTIVE' ? 'Đang hoạt động' : 'Đã lưu trữ'}
                    </StatusBadge>
                  </div>

                  <h2 className="mt-3 text-base font-semibold text-[var(--color-text)]">
                    <Link
                      to={`/classes/${cls.classId}`}
                      className="hover:text-[var(--color-primary)] hover:underline"
                    >
                      {cls.className}
                    </Link>
                  </h2>
                  <p className="mt-0.5 text-xs font-medium text-[var(--color-primary)]">
                    {cls.subjectName}
                  </p>
                  <p className="mt-1 text-xs text-[var(--color-text-muted)]">
                    Giảng viên: {cls.teacherName}
                  </p>

                  {!isStudent && (
                    <div className="mt-3 flex items-center justify-between rounded-lg border border-[var(--color-border)] bg-[var(--color-bg)] px-3 py-1.5">
                      <span className="text-xs text-[var(--color-text-muted)]">
                        Mã lớp:{' '}
                        <code className="font-mono-code font-semibold text-[var(--color-text)]">
                          {cls.joinCode}
                        </code>
                      </span>
                      <button
                        type="button"
                        onClick={() => void handleCopyCode(cls)}
                        aria-label={`Sao chép mã lớp ${cls.joinCode}`}
                        className="inline-flex items-center gap-1 rounded px-1.5 py-0.5 text-xs font-medium text-[var(--color-primary)] hover:bg-[var(--color-primary-soft)]"
                      >
                        {copiedId === cls.classId ? (
                          <>
                            <Check size={13} aria-hidden="true" />
                            Đã chép
                          </>
                        ) : (
                          <>
                            <Copy size={13} aria-hidden="true" />
                            Chép
                          </>
                        )}
                      </button>
                    </div>
                  )}
                </div>

                <div className="mt-4 flex items-center justify-between gap-2 border-t border-[var(--color-border)] pt-3">
                  <span className="inline-flex items-center gap-1.5 text-xs text-[var(--color-text-muted)]">
                    <Users size={15} aria-hidden="true" />
                    {cls.memberCount} sinh viên
                  </span>
                  <div className="flex items-center gap-2">
                    {!isStudent && cls.status === 'ACTIVE' && (
                      <button
                        type="button"
                        onClick={() => setArchiveTarget(cls)}
                        aria-label={`Lưu trữ lớp ${cls.className}`}
                        title="Lưu trữ lớp học"
                        className="inline-flex items-center gap-1 rounded-md px-2 py-1 text-xs font-medium text-[var(--color-text-muted)] hover:bg-amber-50 hover:text-[var(--color-warning-text)]"
                      >
                        <Archive size={13} aria-hidden="true" />
                        Lưu trữ
                      </button>
                    )}
                    <Link
                      to={`/classes/${cls.classId}`}
                      className="inline-flex items-center gap-1 text-xs font-semibold text-[var(--color-primary)] hover:text-[var(--color-primary-hover)]"
                    >
                      Mở lớp học
                      <ArrowRight size={14} aria-hidden="true" />
                    </Link>
                  </div>
                </div>
              </article>
            ))}
          </div>
        )}
      </section>

      {/* Modal Tao lop hoc (TEACHER) */}
      <dialog
        ref={createDialogRef}
        aria-labelledby="create-class-title"
        onCancel={(e) => {
          e.preventDefault();
          if (!createBusy) setCreateOpen(false);
        }}
        onClick={(e) => {
          if (e.target === e.currentTarget && !createBusy) setCreateOpen(false);
        }}
        className="m-auto w-[min(480px,calc(100vw-2rem))] rounded-xl border border-[var(--color-border)] bg-[var(--color-surface)] p-0 text-[var(--color-text)] shadow-xl backdrop:bg-[var(--color-overlay)]"
      >
        <form onSubmit={(e) => void handleCreateClass(e)} className="p-5">
          <div className="flex items-center justify-between border-b border-[var(--color-border)] pb-3">
            <h2 id="create-class-title" className="text-base font-semibold">
              Tạo lớp học mới
            </h2>
            <button
              type="button"
              disabled={createBusy}
              aria-label="Đóng cửa sổ tạo lớp"
              onClick={() => setCreateOpen(false)}
              className="rounded-lg p-1 text-slate-500 hover:bg-slate-100"
            >
              <X size={18} aria-hidden="true" />
            </button>
          </div>

          <div className="mt-4 space-y-4">
            {createError && (
              <ErrorPanel
                compact
                error={createError}
                onDismiss={() => setCreateError(null)}
              />
            )}

            <div>
              <label
                htmlFor="new-class-name"
                className="mb-1 block text-sm font-medium"
              >
                Tên lớp học <span className="text-[var(--color-danger)]">*</span>
              </label>
              <input
                id="new-class-name"
                type="text"
                required
                placeholder="Ví dụ: Lập trình Mạng máy tính - N02"
                value={className}
                disabled={createBusy}
                onChange={(e) => setClassName(e.target.value)}
                className="h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-sm outline-none focus:border-[var(--color-primary)]"
              />
            </div>

            <div>
              <div className="mb-1.5 flex items-center justify-between">
                <label className="text-sm font-medium">
                  Môn học <span className="text-[var(--color-danger)]">*</span>
                </label>
                <button
                  type="button"
                  onClick={() =>
                    setSubjectMode((m) => (m === 'existing' ? 'new' : 'existing'))
                  }
                  className="text-xs font-medium text-[var(--color-primary)] hover:underline"
                >
                  {subjectMode === 'existing'
                    ? '+ Thêm môn mới'
                    : 'Chọn môn có sẵn'}
                </button>
              </div>

              {subjectMode === 'existing' ? (
                <select
                  aria-label="Chọn môn học"
                  value={subjectId}
                  disabled={createBusy}
                  onChange={(e) => setSubjectId(e.target.value)}
                  className="h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-sm outline-none focus:border-[var(--color-primary)]"
                >
                  {subjects.map((s) => (
                    <option key={s.subjectId} value={s.subjectId}>
                      {s.subjectName}
                    </option>
                  ))}
                </select>
              ) : (
                <input
                  type="text"
                  required
                  placeholder="Nhập tên môn học mới (chuẩn hóa khoảng trắng)"
                  value={newSubjectName}
                  disabled={createBusy}
                  onChange={(e) => setNewSubjectName(e.target.value)}
                  className="h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-sm outline-none focus:border-[var(--color-primary)]"
                />
              )}
            </div>

            <div>
              <label
                htmlFor="new-class-desc"
                className="mb-1 block text-sm font-medium"
              >
                Mô tả (tùy chọn)
              </label>
              <textarea
                id="new-class-desc"
                rows={3}
                placeholder="Thông tin lịch học, phòng lab hoặc ghi chú lớp…"
                value={description}
                disabled={createBusy}
                onChange={(e) => setDescription(e.target.value)}
                className="w-full rounded-lg border border-[var(--color-border-strong)] bg-white p-3 text-sm outline-none focus:border-[var(--color-primary)]"
              />
            </div>

            <p className="text-xs text-[var(--color-text-muted)]">
              Hệ thống sẽ tự động sinh mã tham gia (JoinCode) 8 ký tự duy nhất sau
              khi tạo lớp.
            </p>
          </div>

          <div className="mt-5 flex items-center justify-end gap-2 border-t border-[var(--color-border)] pt-4">
            <button
              type="button"
              disabled={createBusy}
              onClick={() => setCreateOpen(false)}
              className="inline-flex h-10 items-center rounded-lg border border-[var(--color-border-strong)] bg-white px-4 text-sm font-medium hover:bg-[var(--color-control-hover)]"
            >
              Hủy
            </button>
            <button
              type="submit"
              disabled={createBusy || !className.trim()}
              className="inline-flex h-10 items-center rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white hover:bg-[var(--color-primary-hover)] disabled:opacity-50"
            >
              {createBusy ? 'Đang tạo…' : 'Tạo lớp học'}
            </button>
          </div>
        </form>
      </dialog>

      {/* Modal Tham gia lop bang JoinCode (STUDENT) */}
      <dialog
        ref={joinDialogRef}
        aria-labelledby="join-class-title"
        onCancel={(e) => {
          e.preventDefault();
          if (!joinBusy) setJoinOpen(false);
        }}
        onClick={(e) => {
          if (e.target === e.currentTarget && !joinBusy) setJoinOpen(false);
        }}
        className="m-auto w-[min(440px,calc(100vw-2rem))] rounded-xl border border-[var(--color-border)] bg-[var(--color-surface)] p-0 text-[var(--color-text)] shadow-xl backdrop:bg-[var(--color-overlay)]"
      >
        <form onSubmit={(e) => void handleJoinClass(e)} className="p-5">
          <div className="flex items-center justify-between border-b border-[var(--color-border)] pb-3">
            <h2 id="join-class-title" className="text-base font-semibold">
              Tham gia lớp bằng mã lớp
            </h2>
            <button
              type="button"
              disabled={joinBusy}
              aria-label="Đóng cửa sổ tham gia lớp"
              onClick={() => setJoinOpen(false)}
              className="rounded-lg p-1 text-slate-500 hover:bg-slate-100"
            >
              <X size={18} aria-hidden="true" />
            </button>
          </div>

          <div className="mt-4 space-y-3">
            {joinError && (
              <ErrorPanel
                compact
                error={joinError}
                onDismiss={() => setJoinError(null)}
              />
            )}

            <div>
              <label
                htmlFor="join-code-input"
                className="mb-1 block text-sm font-medium"
              >
                Mã lớp (JoinCode)
              </label>
              <input
                id="join-code-input"
                type="text"
                required
                maxLength={12}
                placeholder="Ví dụ: OS2026C3"
                value={joinCode}
                disabled={joinBusy}
                onChange={(e) => setJoinCode(e.target.value.toUpperCase())}
                className="font-mono-code h-10 w-full rounded-lg border border-[var(--color-border-strong)] bg-white px-3 text-sm tracking-wider uppercase outline-none focus:border-[var(--color-primary)]"
              />
              {isMockMode() && (
                <p className="mt-1.5 text-xs text-[var(--color-text-muted)]">
                  Mã mẫu GĐ 1: <code className="font-mono-code">OS2026C3</code>{' '}
                  (lớp đang mở) hoặc{' '}
                  <code className="font-mono-code">SEC2025X</code> (test lỗi 409
                  lớp đã lưu trữ).
                </p>
              )}
            </div>
          </div>

          <div className="mt-5 flex items-center justify-end gap-2 border-t border-[var(--color-border)] pt-4">
            <button
              type="button"
              disabled={joinBusy}
              onClick={() => setJoinOpen(false)}
              className="inline-flex h-10 items-center rounded-lg border border-[var(--color-border-strong)] bg-white px-4 text-sm font-medium hover:bg-[var(--color-control-hover)]"
            >
              Hủy
            </button>
            <button
              type="submit"
              disabled={joinBusy || !joinCode.trim()}
              className="inline-flex h-10 items-center rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white hover:bg-[var(--color-primary-hover)] disabled:opacity-50"
            >
              {joinBusy ? 'Đang tham gia…' : 'Tham gia lớp'}
            </button>
          </div>
        </form>
      </dialog>

      <ConfirmDialog
        open={archiveTarget !== null}
        title="Lưu trữ lớp học này?"
        description={`Lớp "${archiveTarget?.className ?? ''}" sẽ chuyển sang trạng thái ARCHIVED, ngừng nhận thành viên mới và bài nộp mới.`}
        details="Toàn bộ bài tập, lịch sử nộp bài và bảng điểm cũ của lớp vẫn được giữ nguyên để tra cứu và xuất dữ liệu."
        confirmLabel="Lưu trữ lớp"
        tone="warning"
        loading={archiveBusy}
        onConfirm={handleConfirmArchive}
        onCancel={() => setArchiveTarget(null)}
      />

      <ConfirmDialog
        open={logoutOpen}
        title="Đăng xuất khỏi hệ thống?"
        description="Phiên làm việc hiện tại trên máy này sẽ được kết thúc."
        confirmLabel="Đăng xuất"
        tone="primary"
        loading={logoutBusy}
        onConfirm={handleConfirmLogout}
        onCancel={() => setLogoutOpen(false)}
      />
    </AppShell>
  );
}
