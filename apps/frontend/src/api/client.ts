import axios from 'axios';

/**
 * Axios client nen tang (Bao mo rong interceptor RTT/2 va xu ly 401/403 o B1-1).
 * - withCredentials: gui session cookie HttpOnly trong cung origin LAN.
 * - xsrfCookieName / xsrfHeaderName: khop CookieCsrfTokenRepository cua Spring Security.
 */
export const apiClient = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api/v1',
  withCredentials: true,
  xsrfCookieName: 'XSRF-TOKEN',
  xsrfHeaderName: 'X-XSRF-TOKEN',
  timeout: 180_000,
});

export interface ServerClockSync {
  serverTime: string;
  epochMs: number;
  rttMs: number;
  offsetMs: number;
}

/**
 * Dong bo dong ho kieu SNTP don gian:
 * offset = serverTime - (t0 + RTT/2).
 */
export async function syncServerClock(): Promise<ServerClockSync> {
  const t0 = Date.now();
  const { data } = await apiClient.get<{ serverTime: string; epochMs: number }>('/time');
  const t1 = Date.now();
  const rttMs = t1 - t0;
  const offsetMs = data.epochMs - (t0 + rttMs / 2);
  return { serverTime: data.serverTime, epochMs: data.epochMs, rttMs, offsetMs };
}
