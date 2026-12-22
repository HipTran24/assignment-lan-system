import type { ReactNode } from 'react';

export function StatusBadge({
  children,
  tone = 'green',
}: {
  children: ReactNode;
  tone?: 'green' | 'amber' | 'red' | 'blue';
}) {
  return <span className={'badge ' + tone}>{children}</span>;
}
export function StatCard({
  title,
  children,
}: {
  title: string;
  children: ReactNode;
}) {
  return (
    <section className="panel">
      <h2>{title}</h2>
      {children}
    </section>
  );
}
export function DataTable({
  columns,
  children,
}: {
  columns: string[];
  children: ReactNode;
}) {
  return (
    <div
      role="region"
      aria-label={columns.join(', ')}
      tabIndex={0}
      className="overflow-auto"
    >
      <table className="w-full text-left whitespace-nowrap">
        <thead>
          <tr className="border-b border-[var(--color-border)] text-xs font-semibold text-[var(--color-text-muted)]">
            {columns.map((c, idx) => (
              <th scope="col" key={c || `col-${idx}`} className="py-2.5 pr-4">
                {c}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>{children}</tbody>
      </table>
    </div>
  );
}
export function EmptyState({ children }: { children: ReactNode }) {
  return <p className="p-5 text-center text-slate-600">{children}</p>;
}
export function LoadingSkeleton() {
  return (
    <div
      role="status"
      aria-label="Đang tải"
      className="motion-safe:animate-pulse h-24 rounded-xl bg-slate-200"
    />
  );
}
