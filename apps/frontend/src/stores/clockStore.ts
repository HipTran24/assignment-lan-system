import { useCallback, useEffect, useState } from 'react';
import { syncServerClock } from '../api/client';
import {
  getClockState,
  getServerNowMs,
  subscribeClock,
  type ClockSyncState,
} from '../api/serverClock';

const RESYNC_INTERVAL_MS = 5 * 60 * 1000;

let activeConsumers = 0;
let intervalId: ReturnType<typeof setInterval> | null = null;
let initialSyncStarted = false;

async function triggerSafeSync() {
  try {
    await syncServerClock();
  } catch {
    // Giu lai do lech cu neu tam thoi mat mang
  }
}

/**
 * Hook dong bo dong ho server (RTT/2) dung chung cho CountdownTimer & SystemStatusPage.
 * Tu dong dong bo lan dau va dinh ky moi 5 phut khi co component dang mount.
 */
export function useServerClock() {
  const [clock, setClock] = useState<ClockSyncState>(getClockState);

  useEffect(() => {
    const unsubscribe = subscribeClock(setClock);
    activeConsumers += 1;

    if (!initialSyncStarted) {
      initialSyncStarted = true;
      void triggerSafeSync();
    }

    if (!intervalId) {
      intervalId = setInterval(() => {
        void triggerSafeSync();
      }, RESYNC_INTERVAL_MS);
    }

    return () => {
      unsubscribe();
      activeConsumers = Math.max(0, activeConsumers - 1);
      if (activeConsumers === 0 && intervalId) {
        clearInterval(intervalId);
        intervalId = null;
      }
    };
  }, []);

  const syncNow = useCallback(async () => {
    return syncServerClock();
  }, []);

  return {
    ...clock,
    getServerNowMs,
    syncNow,
  };
}
