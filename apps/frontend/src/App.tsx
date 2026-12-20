import { mockAssignmentDetail, mockSubmissions, mockSystemStatus } from './mocks';

/**
 * Trang khoi tao tam (H1-1).
 * - Tien thay the bang AppShell + trang mau /assignments/:id (T1-2, T1-3).
 * - Bao gan routing, Auth store va Axios client (B1-1..B1-3).
 */
export default function App() {
  const useMock = import.meta.env.VITE_USE_MOCK !== 'false';

  return (
    <main className="min-h-screen bg-[var(--color-bg)] px-6 py-12">
      <div className="mx-auto max-w-4xl rounded-xl border border-[var(--color-border)] bg-[var(--color-surface)] p-8 shadow-sm">
        <div className="mb-4 inline-flex items-center gap-2 rounded-full bg-[var(--color-primary-soft)] px-3 py-1 text-xs font-medium text-[var(--color-primary)]">
          <span>LAN · HTTP/1.1 :{mockSystemStatus.httpPort}</span>
          <span>•</span>
          <span>UDP :{mockSystemStatus.discoveryUdpPort}</span>
          <span>•</span>
          <span>{useMock ? 'Mock Mode' : 'Live API'}</span>
        </div>

        <h1 className="text-2xl font-semibold tracking-tight text-[var(--color-text)]">
          Hệ thống nộp bài tập trực tuyến qua mạng LAN
        </h1>
        <p className="mt-2 text-sm text-[var(--color-text-muted)]">
          Codebase khởi tạo sẵn — Java 25 LTS + Spring Boot 4 + React 19 + MySQL 8.0 (Offline 100%).
        </p>

        <div className="mt-6 grid gap-4 sm:grid-cols-2">
          <section className="rounded-lg border border-[var(--color-border)] p-4">
            <h2 className="text-xs font-semibold uppercase tracking-wider text-[var(--color-text-muted)]">
              Bài tập mẫu (Mock Contract)
            </h2>
            <p className="mt-2 font-medium text-[var(--color-text)]">{mockAssignmentDetail.title}</p>
            <p className="mt-1 text-xs text-[var(--color-text-muted)]">
              Lớp: {mockAssignmentDetail.className} · Tệp đề: {mockAssignmentDetail.files.length}
            </p>
          </section>

          <section className="rounded-lg border border-[var(--color-border)] p-4">
            <h2 className="text-xs font-semibold uppercase tracking-wider text-[var(--color-text-muted)]">
              Lịch sử nộp mẫu
            </h2>
            <p className="mt-2 font-medium text-[var(--color-text)]">
              {mockSubmissions.length} phiên bản (mới nhất: Attempt #{mockSubmissions[0].attemptNo})
            </p>
            <p className="font-mono-code mt-1 truncate text-xs text-[var(--color-text-muted)]">
              SHA-256: {mockSubmissions[0].files[0].sha256.slice(0, 16)}…
            </p>
          </section>
        </div>
      </div>
    </main>
  );
}
