/**
 * Quan ly do lech dong ho client <-> server theo co che SNTP don gian:
 * RTT = t1 - t0
 * offsetMs = serverEpochMs - (t0 + RTT / 2)
 * Gio chuan server tai bat ky thoi diem nao: Date.now() + offsetMs.
 */

export type ClockSyncSource = 'local' | 'http-date' | 'time-api' | 'mock';

export interface ClockSyncState {
  offsetMs: number;
  rttMs: number;
  serverTime: string | null;
  lastSyncedAt: number | null;
  synced: boolean;
  syncing: boolean;
  source: ClockSyncSource;
}

type ClockListener = (state: ClockSyncState) => void;

let state: ClockSyncState = {
  offsetMs: 0,
  rttMs: 0,
  serverTime: null,
  lastSyncedAt: null,
  synced: false,
  syncing: false,
  source: 'local',
};

const listeners = new Set<ClockListener>();

function emit() {
  for (const listener of listeners) {
    listener(state);
  }
}

export function getClockState(): ClockSyncState {
  return state;
}

export function getServerNowMs(): number {
  return Math.round(Date.now() + state.offsetMs);
}

export function subscribeClock(listener: ClockListener): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

export function setClockSyncing(syncing: boolean): void {
  if (state.syncing === syncing) return;
  state = { ...state, syncing };
  emit();
}

export function computeClockOffset(
  t0: number,
  t1: number,
  serverEpochMs: number,
): { rttMs: number; offsetMs: number } {
  const rttMs = Math.max(0, t1 - t0);
  const offsetMs = Math.round(serverEpochMs - (t0 + rttMs / 2));
  return { rttMs, offsetMs };
}

export function applyServerTimeSample(
  t0: number,
  t1: number,
  serverTime: string,
  epochMs: number,
  source: ClockSyncSource = 'time-api',
): { rttMs: number; offsetMs: number } {
  const { rttMs, offsetMs } = computeClockOffset(t0, t1, epochMs);
  state = {
    offsetMs,
    rttMs,
    serverTime,
    lastSyncedAt: t1,
    synced: true,
    syncing: false,
    source,
  };
  emit();
  return { rttMs, offsetMs };
}

/**
 * Fallback dong bo bi dong tu HTTP Date header (chi dung khi chua dong bo bang /api/v1/time).
 */
export function applyHttpDateHeader(
  t0: number,
  t1: number,
  dateHeader: string | undefined,
): void {
  if (!dateHeader || state.source === 'time-api') return;
  const parsedMs = Date.parse(dateHeader);
  if (!Number.isFinite(parsedMs)) return;
  applyServerTimeSample(
    t0,
    t1,
    new Date(parsedMs).toISOString(),
    parsedMs,
    'http-date',
  );
}

export function resetClockState(): void {
  state = {
    offsetMs: 0,
    rttMs: 0,
    serverTime: null,
    lastSyncedAt: null,
    synced: false,
    syncing: false,
    source: 'local',
  };
  emit();
}
