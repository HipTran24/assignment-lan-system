import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import {
  Clock3,
  HardDrive,
  LogOut,
  Network,
  Radio,
  RefreshCw,
  ScrollText,
  Server,
  ShieldAlert,
  ShieldCheck,
} from 'lucide-react';
import { parseProblemDetail, type ApiProblemDetail } from '../../api/problemDetail';
import { systemApi } from '../../api/services';
import { ConfirmDialog } from '../../components/logic/ConfirmDialog';
import { ErrorPanel } from '../../components/logic/ErrorPanel';
import { formatFileSize } from '../../components/logic/fileValidation';
import { LoadingSkeleton, StatusBadge } from '../../components/ui-kit';
import AppShell from '../../layouts/AppShell';
import type { SystemStatusDto } from '../../mocks';
import { useAuth } from '../../stores/authStore';
import { useServerClock } from '../../stores/clockStore';
import { useConnection } from '../LivePage';

const MIN_SAFE_FREE_BYTES = 5 * 1024 * 1024 * 1024;

function formatUptime(seconds: number): string {
  const safe = Math.max(0, Math.floor(seconds));
  const days = Math.floor(safe / 86400);
  const hours = Math.floor((safe % 86400) / 3600);
  const minutes = Math.floor((safe % 3600) / 60);
  const secs = safe % 60;
  const parts: string[] = [];
  if (days > 0) parts.push(`${days} ngày`);
  parts.push(`${String(hours).padStart(2, '0')} giờ`);
  parts.push(`${String(minutes).padStart(2, '0')} phút`);
  if (days === 0) parts.push(`${String(secs).padStart(2, '0')} giây`);
  return parts.join(' ');
}

export default function SystemStatusPage() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const connection = useConnection();
  const { offsetMs, syncNow } = useServerClock();

  const [status, setStatus] = useState<SystemStatusDto | null>(null);
  const [fetchedAtMs, setFetchedAtMs] = useState(() => Date.now());
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<ApiProblemDetail | null>(null);
  const [logoutOpen, setLogoutOpen] = useState(false);
  const [logoutBusy, setLogoutBusy] = useState(false);
  const [tickNow, setTickNow] = useState(() => Date.now());

  useEffect(() => {
    const id = setInterval(() => setTickNow(Date.now()), 1000);
    return () => clearInterval(id);
  }, []);

  const loadStatus = useCallback(
    async (isManualRefresh = false) => {
      if (!user) return;
      if (isManualRefresh) setRefreshing(true);
      else setLoading(true);
      setError(null);
      try {
        const [data] = await Promise.all([
          systemApi.getSystemStatus(user),
          syncNow().catch(() => null),
        ]);
        setStatus(data);
        setFetchedAtMs(Date.now());
      } catch (err) {
        setError(parseProblemDetail(err));
      } finally {
        setLoading(false);
        setRefreshing(false);
      }
    },
    [user, syncNow],
  );

  useEffect(() => {
    void loadStatus(false);
  }, [loadStatus]);

  if (!user) return null;

  const diskHealthy = status ? status.usableDiskBytes >= MIN_SAFE_FREE_BYTES : true;
  const elapsedSinceFetchSec = Math.max(0, Math.floor((tickNow - fetchedAtMs) / 1000));
  const liveUptimeSeconds = status ? status.uptimeSeconds + elapsedSinceFetchSec : 0;
  const serverDate = new Date(tickNow + offsetMs);

  return (
    <AppShell user={user} courses={[]} connection={connection}>
      <section className="mx-auto max-w-5xl space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h1 className="text-2xl font-semibold tracking-tight text-[var(--color-text)]">
              Trạng thái hệ thống
            </h1>
          </div>
          <div className="flex items-center gap-2">
            <button
              type="button"
              disabled={loading || refreshing}
              onClick={() => void loadStatus(true)}
              className="inline-flex h-10 items-center gap-1.5 rounded-lg bg-[var(--color-primary)] px-4 text-sm font-medium text-white hover:bg-[var(--color-primary-hover)] disabled:opacity-50"
            >
              <RefreshCw
                size={15}
                className={refreshing ? 'animate-spin' : ''}
                aria-hidden="true"
              />
              {refreshing ? 'Đang cập nhật…' : 'Làm mới'}
            </button>
            <button
              type="button"
              onClick={() => setLogoutOpen(true)}
              className="inline-flex h-10 items-center gap-1.5 rounded-lg border border-[var(--color-border-strong)] bg-white px-3.5 text-sm font-medium text-[var(--color-text)] hover:bg-[var(--color-control-hover)]"
            >
              <LogOut size={15} aria-hidden="true" />
              Đăng xuất
            </button>
          </div>
        </div>

        {loading ? (
          <div className="grid gap-4 sm:grid-cols-3">
            <LoadingSkeleton />
            <LoadingSkeleton />
            <LoadingSkeleton />
          </div>
        ) : error ? (
          <ErrorPanel error={error} onRetry={() => void loadStatus(false)} />
        ) : (
          status && (
            <>
              <div className="grid gap-4 sm:grid-cols-3">
                <article className="rounded-xl border border-[var(--color-border)] bg-[var(--color-surface)] p-5">
                  <div className="flex items-center gap-2 text-xs font-medium text-[var(--color-text-muted)]">
                    <Network size={16} className="text-[var(--color-primary)]" />
                    Địa chỉ truy cập
                  </div>
                  <p className="font-mono-code mt-2 text-xl font-semibold text-[var(--color-text)]">
                    {status.lanIp}
                  </p>
                  <p className="font-mono-code mt-1 text-xs text-[var(--color-text-muted)]">
                    http://{status.lanIp}:{status.httpPort}
                  </p>
                </article>

                <article className="rounded-xl border border-[var(--color-border)] bg-[var(--color-surface)] p-5">
                  <div className="flex items-center gap-2 text-xs font-medium text-[var(--color-text-muted)]">
                    <HardDrive size={16} className="text-[var(--color-primary)]" />
                    Dung lượng trống
                  </div>
                  <p className="font-mono-code mt-2 text-xl font-semibold text-[var(--color-text)]">
                    {formatFileSize(status.usableDiskBytes)}
                  </p>
                  <div className="mt-1.5">
                    <StatusBadge tone={diskHealthy ? 'green' : 'red'}>
                      {diskHealthy ? 'Đủ dung lượng' : 'Sắp đầy'}
                    </StatusBadge>
                  </div>
                </article>

                <article className="rounded-xl border border-[var(--color-border)] bg-[var(--color-surface)] p-5">
                  <div className="flex items-center gap-2 text-xs font-medium text-[var(--color-text-muted)]">
                    <Clock3 size={16} className="text-[var(--color-primary)]" />
                    Thời gian hoạt động
                  </div>
                  <p className="mt-2 text-lg font-semibold text-[var(--color-text)]">
                    {formatUptime(liveUptimeSeconds)}
                  </p>
                  <div className="mt-1.5">
                    <StatusBadge tone="green">Đang vận hành</StatusBadge>
                  </div>
                </article>
              </div>

              <div className="grid gap-4 md:grid-cols-2">
                <section className="rounded-xl border border-[var(--color-border)] bg-[var(--color-surface)] p-5">
                  <h2 className="flex items-center gap-2 text-base font-semibold text-[var(--color-text)]">
                    <Radio size={18} className="text-[var(--color-primary)]" />
                    Cổng dịch vụ
                  </h2>
                  <dl className="mt-4 divide-y divide-[var(--color-border)] text-sm">
                    <div className="flex items-center justify-between py-2.5">
                      <dt className="text-[var(--color-text-muted)]">Cổng ứng dụng Web</dt>
                      <dd className="font-mono-code font-medium">{status.httpPort}</dd>
                    </div>
                    <div className="flex items-center justify-between py-2.5">
                      <dt className="text-[var(--color-text-muted)]">
                        Cổng tự động tìm máy chủ
                      </dt>
                      <dd className="font-mono-code font-medium">
                        {status.discoveryUdpPort}
                      </dd>
                    </div>
                    <div className="flex items-center justify-between py-2.5">
                      <dt className="text-[var(--color-text-muted)]">
                        Cơ sở dữ liệu
                      </dt>
                      <dd>
                        {status.dbPortExposedToLan ? (
                          <StatusBadge tone="red">
                            <span className="inline-flex items-center gap-1">
                              <ShieldAlert size={13} />
                              Đang mở ra mạng ngoài
                            </span>
                          </StatusBadge>
                        ) : (
                          <StatusBadge tone="green">
                            <span className="inline-flex items-center gap-1">
                              <ShieldCheck size={13} />
                              Chỉ nội bộ máy chủ
                            </span>
                          </StatusBadge>
                        )}
                      </dd>
                    </div>
                  </dl>
                </section>

                <section className="panel">
                  <h2 className="flex items-center gap-2 text-base font-semibold text-[var(--color-text)]">
                    <Server size={18} className="text-[var(--color-primary)]" />
                    Thời gian máy chủ
                  </h2>
                  <p className="font-mono-code mt-2 text-xl font-semibold text-[var(--color-text)]">
                    {serverDate.toLocaleTimeString('vi-VN', {
                      hour12: false,
                      timeZone: 'Asia/Ho_Chi_Minh',
                    })}
                  </p>
                  <p className="mt-1 text-xs text-[var(--color-text-muted)]">
                    {serverDate.toLocaleDateString('vi-VN', {
                      weekday: 'long',
                      day: '2-digit',
                      month: '2-digit',
                      year: 'numeric',
                      timeZone: 'Asia/Ho_Chi_Minh',
                    })}
                  </p>
                  <div className="mt-4 border-t border-[var(--color-border)] pt-3">
                    <Link
                      to="/admin/logs"
                      className="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--color-primary)] hover:underline"
                    >
                      <ScrollText size={14} aria-hidden="true" />
                      Xem nhật ký hệ thống
                    </Link>
                  </div>
                </section>
              </div>
            </>
          )
        )}
      </section>

      <ConfirmDialog
        open={logoutOpen}
        title="Đăng xuất khỏi tài khoản Quản trị?"
        description="Phiên làm việc hiện tại sẽ được đóng."
        confirmLabel="Đăng xuất"
        loading={logoutBusy}
        onConfirm={async () => {
          setLogoutBusy(true);
          try {
            await logout();
            navigate('/login', { replace: true });
          } finally {
            setLogoutBusy(false);
            setLogoutOpen(false);
          }
        }}
        onCancel={() => setLogoutOpen(false)}
      />
    </AppShell>
  );
}
