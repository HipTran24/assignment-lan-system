import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from 'react';
import { setUnauthorizedHandler, syncServerClock } from '../api/client';
import { parseProblemDetail, type ApiProblemDetail } from '../api/problemDetail';
import { authApi } from '../api/services';
import type { Role, UserDto } from '../mocks';

export type AuthStatus = 'loading' | 'authenticated' | 'unauthenticated';

export interface AuthContextValue {
  user: UserDto | null;
  status: AuthStatus;
  isAuthenticated: boolean;
  isLoading: boolean;
  error: ApiProblemDetail | null;
  login: (username: string, password: string) => Promise<UserDto>;
  loginAsMockRole: (role: Role) => Promise<UserDto>;
  logout: () => Promise<void>;
  refreshSession: () => Promise<UserDto | null>;
  clearError: () => void;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<UserDto | null>(null);
  const [status, setStatus] = useState<AuthStatus>('loading');
  const [error, setError] = useState<ApiProblemDetail | null>(null);

  const refreshSession = useCallback(async (): Promise<UserDto | null> => {
    setStatus('loading');
    try {
      const profile = await authApi.me();
      setUser(profile);
      setStatus('authenticated');
      setError(null);
      return profile;
    } catch {
      setUser(null);
      setStatus('unauthenticated');
      return null;
    }
  }, []);

  useEffect(() => {
    let active = true;

    async function bootstrap() {
      // Dong bo dong ho server RTT/2 ngay khi khoi dong app
      void syncServerClock().catch(() => {});
      try {
        const profile = await authApi.me();
        if (!active) return;
        setUser(profile);
        setStatus('authenticated');
      } catch {
        if (!active) return;
        setUser(null);
        setStatus('unauthenticated');
      }
    }

    void bootstrap();

    setUnauthorizedHandler(() => {
      setUser(null);
      setStatus('unauthenticated');
    });

    return () => {
      active = false;
      setUnauthorizedHandler(null);
    };
  }, []);

  const login = useCallback(async (username: string, password: string): Promise<UserDto> => {
    setError(null);
    try {
      const profile = await authApi.login(username, password);
      setUser(profile);
      setStatus('authenticated');
      void syncServerClock().catch(() => {});
      return profile;
    } catch (err) {
      const problem = parseProblemDetail(err);
      setError(problem);
      throw problem;
    }
  }, []);

  const loginAsMockRole = useCallback(async (role: Role): Promise<UserDto> => {
    setError(null);
    const profile = await authApi.loginAsMockRole(role);
    setUser(profile);
    setStatus('authenticated');
    void syncServerClock().catch(() => {});
    return profile;
  }, []);

  const logout = useCallback(async (): Promise<void> => {
    try {
      await authApi.logout();
    } finally {
      setUser(null);
      setStatus('unauthenticated');
      setError(null);
    }
  }, []);

  const clearError = useCallback(() => {
    setError(null);
  }, []);

  const value = useMemo<AuthContextValue>(
    () => ({
      user,
      status,
      isAuthenticated: status === 'authenticated' && user !== null,
      isLoading: status === 'loading',
      error,
      login,
      loginAsMockRole,
      logout,
      refreshSession,
      clearError,
    }),
    [user, status, error, login, loginAsMockRole, logout, refreshSession, clearError],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useOptionalAuth(): AuthContextValue | null {
  return useContext(AuthContext);
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth phai duoc su dung ben trong <AuthProvider>.');
  }
  return ctx;
}
