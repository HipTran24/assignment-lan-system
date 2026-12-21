import { useEffect, useRef, useState, type ReactNode } from 'react';
import { ChevronLeft, ChevronRight, Ellipsis, Search, X } from 'lucide-react';
import { EmptyState } from '../../components/ui-kit';

export function Header({
  title,
  description,
  children,
}: {
  title: string;
  description: string;
  children: ReactNode;
}) {
  return (
    <header>
      <div>
        <h1>{title}</h1>
        <p>{description}</p>
      </div>
      {children}
    </header>
  );
}
export function SearchBox({
  placeholder,
  value,
  change,
}: {
  placeholder: string;
  value: string;
  change: (v: string) => void;
}) {
  return (
    <label className="ad-search">
      <Search size={17} />
      <input
        type="search"
        aria-label={placeholder}
        placeholder={placeholder}
        value={value}
        onChange={(e) => change(e.target.value)}
      />
    </label>
  );
}
export const clean = (s: string) =>
  s
    .trim()
    .toLowerCase()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replaceAll('đ', 'd');

export function Grid<T>({
  rows,
  columns,
  unit,
  render,
  size = 10,
}: {
  rows: T[];
  columns: string[];
  unit: string;
  size?: number;
  render: (row: T, i: number) => ReactNode;
}) {
  const [page, go] = useState(1),
    total = Math.ceil(rows.length / size),
    current = Math.min(page, total || 1),
    start = (current - 1) * size;
  const pages = Array.from({ length: total }, (_, i) => i + 1).filter(
    (n) => total <= 5 || n === 1 || n === total || Math.abs(n - current) <= 1,
  );
  return (
    <section className="panel ad-grid">
      <table aria-label={unit}>
        <thead>
          <tr>
            {columns.map((c) => (
              <th key={c}>{c}</th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.slice(start, start + size).map((r, i) => render(r, start + i))}
        </tbody>
      </table>
      {!rows.length ? (
        <EmptyState>Không có {unit} phù hợp.</EmptyState>
      ) : (
        <footer>
          Hiển thị {start + 1}–{Math.min(start + size, rows.length)} trong{' '}
          {rows.length} {unit}
          <nav aria-label={'Trang ' + unit}>
            <button
              disabled={current === 1}
              aria-label="Trang trước"
              onClick={() => go(current - 1)}
            >
              <ChevronLeft />
            </button>
            {pages.map((n, i) => (
              <span key={n}>
                {n - pages[i - 1] > 1 ? ' … ' : ''}
                <button
                  aria-current={current === n ? 'page' : undefined}
                  onClick={() => go(n)}
                >
                  {n}
                </button>
              </span>
            ))}
            <button
              disabled={current === total}
              aria-label="Trang sau"
              onClick={() => go(current + 1)}
            >
              <ChevronRight />
            </button>
          </nav>
        </footer>
      )}
    </section>
  );
}
export function Actions({
  label,
  children,
}: {
  label: string;
  children: ReactNode;
}) {
  const ref = useRef<HTMLDetailsElement>(null);
  const [above, setAbove] = useState(false);
  return (
    <details
      className="ad-actions"
      ref={ref}
      onBlur={(e) => {
        if (!e.currentTarget.contains(e.relatedTarget))
          e.currentTarget.open = false;
      }}
      onKeyDown={(e) => {
        if (e.key === 'Escape') {
          e.currentTarget.open = false;
          e.currentTarget.querySelector('summary')?.focus();
        }
      }}
    >
      <summary
        aria-label={'Thao tác ' + label}
        onClick={(e) =>
          setAbove(
            e.currentTarget.getBoundingClientRect().bottom > innerHeight - 165,
          )
        }
      >
        <Ellipsis />
      </summary>
      <div
        className={above ? 'ad-up' : ''}
        onClick={() => {
          if (ref.current) {
            ref.current.open = false;
            ref.current.querySelector('summary')?.focus();
          }
        }}
      >
        {children}
      </div>
    </details>
  );
}
export function Modal({
  title,
  close,
  children,
  drawer = false,
}: {
  title: string;
  close: () => void;
  children: ReactNode;
  drawer?: boolean;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const el = ref.current!;
    el.showModal();
    return () => el.close();
  }, []);
  return (
    <dialog
      ref={ref}
      aria-label={title}
      className={drawer ? 'ad-side' : ''}
      onCancel={close}
      onClick={(e) => {
        if (e.target === e.currentTarget) close();
      }}
    >
      <div>
        <header>
          <h2>{title}</h2>
          <button type="button" aria-label="Đóng" onClick={close}>
            <X />
          </button>
        </header>
        {children}
      </div>
    </dialog>
  );
}
export function Footer({
  close,
  submit,
  danger,
}: {
  close: () => void;
  submit?: string;
  danger?: boolean;
}) {
  return (
    <footer>
      <button type="button" onClick={close}>
        {submit ? 'Hủy' : 'Đóng'}
      </button>
      {submit && (
        <button type="submit" className={danger ? 'ad-danger' : 'ad-main'}>
          {submit}
        </button>
      )}
    </footer>
  );
}
