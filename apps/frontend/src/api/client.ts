import axios, { type InternalAxiosRequestConfig } from 'axios';
import {
  applyHttpDateHeader,
  applyServerTimeSample,
  setClockSyncing,
} from './serverClock';

export interface ServerClockSync {
  serverTime: string;
  epochMs: number;
  rttMs: number;
  offsetMs: number;
}

interface TimedRequestConfig extends InternalAxiosRequestConfig {
  _requestStartMs?: number;
  _skipUnauthorizedHandler?: boolean;
}

type UnauthorizedHandler = () => void;

let unauthorizedHandler: UnauthorizedHandler | null = null;

export function setUnauthorizedHandler(handler: UnauthorizedHandler | null): void {
  unauthorizedHandler = handler;
}

export function isMockMode(): boolean {
  return import.meta.env.VITE_USE_MOCK !== 'false';
}

function readCookie(name: string): string | null {
  if (typeof document === 'undefined' || !document.cookie) return null;
  const prefix = `${encodeURIComponent(name)}=`;
  const parts = document.cookie.split(';');
  for (const part of parts) {
    const trimmed = part.trim();
    if (trimmed.startsWith(prefix)) {
      try {
        return decodeURIComponent(trimmed.slice(prefix.length));
      } catch {
        return trimmed.slice(prefix.length);
      }
    }
  }
  return null;
}

const MUTATING_METHODS = new Set(['post', 'put', 'patch', 'delete']);

/**
 * Axios client chuan cua he thong LAN:
 * - withCredentials: gui session cookie HttpOnly (LANSUBMIT_SESSION) cung origin LAN.
 * - xsrfCookieName / xsrfHeaderName + request interceptor: luon gan X-XSRF-TOKEN cho request ghi.
 * - response interceptor: do RTT/2 tu GET /api/v1/time (hoac HTTP Date header) & bat 401 het phien.
 */
export const apiClient = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api/v1',
  withCredentials: true,
  xsrfCookieName: 'XSRF-TOKEN',
  xsrfHeaderName: 'X-XSRF-TOKEN',
  timeout: 180_000,
});

apiClient.interceptors.request.use((config) => {
  const timedConfig = config as TimedRequestConfig;
  timedConfig._requestStartMs = Date.now();

  const method = (config.method || 'get').toLowerCase();
  if (MUTATING_METHODS.has(method)) {
    const xsrfToken = readCookie('XSRF-TOKEN');
    if (xsrfToken && !config.headers.has('X-XSRF-TOKEN')) {
      config.headers.set('X-XSRF-TOKEN', xsrfToken);
    }
  }

  return config;
});

apiClient.interceptors.response.use(
  (response) => {
    const timedConfig = response.config as TimedRequestConfig;
    const t0 = timedConfig._requestStartMs ?? Date.now();
    const t1 = Date.now();

    const url = response.config.url || '';
    const payload = response.data as
      | { serverTime?: unknown; epochMs?: unknown }
      | undefined;

    if (
      url.endsWith('/time') &&
      payload &&
      typeof payload.serverTime === 'string' &&
      typeof payload.epochMs === 'number'
    ) {
      applyServerTimeSample(t0, t1, payload.serverTime, payload.epochMs, 'time-api');
    } else {
      const dateHeader =
        typeof response.headers?.date === 'string'
          ? response.headers.date
          : undefined;
      applyHttpDateHeader(t0, t1, dateHeader);
    }

    return response;
  },
  (error) => {
    if (axios.isAxiosError(error)) {
      const status = error.response?.status;
      const timedConfig = error.config as TimedRequestConfig | undefined;
      const url = timedConfig?.url || '';
      const isAuthBootstrap =
        url.endsWith('/auth/login') ||
        url.endsWith('/auth/me') ||
        Boolean(timedConfig?._skipUnauthorizedHandler);

      if (status === 401 && !isAuthBootstrap && unauthorizedHandler) {
        unauthorizedHandler();
      }
    }
    return Promise.reject(error);
  },
);

/**
 * Dong bo dong ho kieu SNTP don gian qua GET /api/v1/time:
 * RTT = t1 - t0; offsetMs = epochMs - (t0 + RTT/2).
 */
export async function syncServerClock(): Promise<ServerClockSync> {
  setClockSyncing(true);
  try {
    if (isMockMode()) {
      const t0 = Date.now();
      const now = new Date();
      const serverTime = now.toISOString();
      const epochMs = now.getTime();
      const t1 = Date.now();
      const { rttMs, offsetMs } = applyServerTimeSample(
        t0,
        t1,
        serverTime,
        epochMs,
        'mock',
      );
      return { serverTime, epochMs, rttMs, offsetMs };
    }

    const t0 = Date.now();
    const { data } = await apiClient.get<{ serverTime: string; epochMs: number }>(
      '/time',
    );
    const t1 = Date.now();
    const { rttMs, offsetMs } = applyServerTimeSample(
      t0,
      t1,
      data.serverTime,
      data.epochMs,
      'time-api',
    );
    return {
      serverTime: data.serverTime,
      epochMs: data.epochMs,
      rttMs,
      offsetMs,
    };
  } catch (err) {
    setClockSyncing(false);
    throw err;
  }
}
