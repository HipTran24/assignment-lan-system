import { useEffect, useMemo, useRef, useState } from 'react';
import { Clock3, LockKeyhole } from 'lucide-react';
import { useServerClock } from '../../stores/clockStore';

export type CountdownPhase = 'open' | 'late' | 'closed';

export interface CountdownTimerProps {
  dueAt: string;
  lateUntil?: string | null;
  isLocked?: boolean;
  variant?: 'cards' | 'inline';
  showSyncMeta?: boolean;
  onPhaseChange?: (phase: CountdownPhase) => void;
}

interface CountdownSnapshot {
  phase: CountdownPhase;
  remainingSeconds: number;
  days: number;
  hours: number;
  minutes: number;
  seconds: number;
}

function computeCountdown(
  serverNowMs: number,
  dueMs: number,
  lateMs: number | null,
  isLocked: boolean,
): CountdownSnapshot {
  const finalDeadlineMs = lateMs !== null && lateMs > dueMs ? lateMs : dueMs;

  if (isLocked || !Number.isFinite(dueMs) || serverNowMs >= finalDeadlineMs) {
    return {
      phase: 'closed',
      remainingSeconds: 0,
      days: 0,
      hours: 0,
      minutes: 0,
      seconds: 0,
    };
  }

  const isLate = serverNowMs >= dueMs;
  const targetMs = isLate ? finalDeadlineMs : dueMs;
  const remainingSeconds = Math.max(0, Math.floor((targetMs - serverNowMs) / 1000));

  const days = Math.floor(remainingSeconds / 86400);
  const hours = Math.floor((remainingSeconds % 86400) / 3600);
  const minutes = Math.floor((remainingSeconds % 3600) / 60);
  const seconds = remainingSeconds % 60;

  return {
    phase: isLate ? 'late' : 'open',
    remainingSeconds,
    days,
    hours,
    minutes,
    seconds,
  };
}

function pad2(n: number): string {
  return String(n).padStart(2, '0');
}

/**
 * Dong ho dem nguoc han nop bai dong bo theo gio server (bu tre RTT/2 tu GET /api/v1/time).
 * - variant="cards": khop bo cuc .countdown cua trang AssignmentDetail (Tien thiet ke).
 * - variant="inline": dang gon cho bang danh sach bai tap.
 */
export function CountdownTimer({
  dueAt,
  lateUntil = null,
  isLocked = false,
  variant = 'cards',
  showSyncMeta = true,
  onPhaseChange,
}: CountdownTimerProps) {
  const { offsetMs, rttMs, synced, source } = useServerClock();
  const [tickNow, setTickNow] = useState(() => Date.now());
  const prevPhaseRef = useRef<CountdownPhase | null>(null);

  useEffect(() => {
    const id = setInterval(() => setTickNow(Date.now()), 1000);
    return () => clearInterval(id);
  }, []);

  const dueMs = useMemo(() => Date.parse(dueAt), [dueAt]);
  const lateMs = useMemo(
    () => (lateUntil ? Date.parse(lateUntil) : null),
    [lateUntil],
  );

  const serverNowMs = tickNow + offsetMs;
  const snap = useMemo(
    () => computeCountdown(serverNowMs, dueMs, lateMs, isLocked),
    [serverNowMs, dueMs, lateMs, isLocked],
  );

  useEffect(() => {
    if (prevPhaseRef.current !== snap.phase) {
      prevPhaseRef.current = snap.phase;
      onPhaseChange?.(snap.phase);
    }
  }, [snap.phase, onPhaseChange]);

  const urgent = snap.phase === 'open' && snap.remainingSeconds < 3600;
  const label =
    snap.phase === 'closed'
      ? isLocked
        ? 'Đã khóa nhận bài'
        : 'Đã hết hạn nộp bài'
      : snap.phase === 'late'
        ? 'Thời gian nộp trễ còn lại'
        : 'Thời gian còn lại';

  const syncTooltip = synced
    ? `Đồng bộ giờ server (${source === 'mock' ? 'Mock' : 'RTT/2'}: RTT ${rttMs} ms, lệch ${offsetMs >= 0 ? '+' : ''}${offsetMs} ms)`
    : 'Đang dùng giờ trình duyệt cục bộ';

  if (variant === 'inline') {
    const toneClass =
      snap.phase === 'closed'
        ? 'text-[var(--color-danger)] bg-[var(--color-danger-soft)] border-red-200'
        : snap.phase === 'late' || urgent
          ? 'text-[var(--color-warning-text)] bg-[var(--color-warning-soft)] border-amber-200'
          : 'text-[var(--color-success-text)] bg-[var(--color-success-soft)] border-emerald-200';

    return (
      <span
        role="timer"
        aria-label={label}
        title={syncTooltip}
        className={`font-mono-code inline-flex items-center gap-1.5 rounded-lg border px-2.5 py-1 text-xs font-medium ${toneClass}`}
      >
        {snap.phase === 'closed' ? (
          <>
            <LockKeyhole size={13} aria-hidden="true" />
            <span>{label}</span>
          </>
        ) : (
          <>
            <Clock3 size={13} aria-hidden="true" />
            <span>
              {snap.days > 0 ? `${snap.days}d ` : ''}
              {pad2(snap.hours)}:{pad2(snap.minutes)}:{pad2(snap.seconds)}
            </span>
          </>
        )}
      </span>
    );
  }

  const units: ReadonlyArray<[string, number]> = [
    ['Ngày', snap.days],
    ['Giờ', snap.hours],
    ['Phút', snap.minutes],
    ['Giây', snap.seconds],
  ];

  return (
    <div className="space-y-1.5" title={syncTooltip}>
      <div
        className="countdown"
        role="timer"
        aria-label={label}
        style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(4, minmax(0, 1fr))',
          gap: '8px',
        }}
      >
        {units.map(([unitLabel, value]) => (
          <div
            key={unitLabel}
            className={
              snap.phase === 'closed'
                ? 'border-red-200 bg-[var(--color-danger-soft)]'
                : snap.phase === 'late' || urgent
                  ? 'border-amber-200 bg-[var(--color-warning-soft)]'
                  : ''
            }
          >
            <strong>{pad2(value)}</strong>
            <small>{unitLabel}</small>
          </div>
        ))}
      </div>

      {showSyncMeta && (
        <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] text-[var(--color-text-muted)]">
          <span
            className={
              snap.phase === 'closed'
                ? 'font-medium text-[var(--color-danger)]'
                : snap.phase === 'late'
                  ? 'font-medium text-[var(--color-warning-text)]'
                  : ''
            }
          >
            {label}
          </span>
          <span className="font-mono-code">
            {synced
              ? `Server clock · RTT ${rttMs}ms · ${offsetMs >= 0 ? '+' : ''}${offsetMs}ms`
              : 'Local clock'}
          </span>
        </div>
      )}
    </div>
  );
}

export default CountdownTimer;
