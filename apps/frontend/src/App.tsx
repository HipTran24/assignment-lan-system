import { AuthProvider } from './stores/authStore';
import { AppRouter } from './routes/AppRouter';

/**
 * Diem vao chinh cua ung dung LANClass:
 * - AuthProvider khoi tao phien dang nhap + dong bo dong ho server RTT/2 (GET /api/v1/time).
 * - AppRouter dung mot BrowserRouter duy nhat voi PermissionGate theo 3 vai tro RBAC.
 */
export default function App() {
  return (
    <AuthProvider>
      <AppRouter />
    </AuthProvider>
  );
}
