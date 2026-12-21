import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Users,
  CircleCheck,
  Clock3,
  ClipboardCheck,
  ClipboardList,
  Download,
  FileSpreadsheet,
  Search,
  ArrowLeft,
  ChevronLeft,
  ChevronRight,
  BookOpen,
} from 'lucide-react';
import type { AssignmentDetailDto, GradeDto } from '../../mocks';
import Dropdown from '../../components/ui-kit/Dropdown';
import { EmptyState, StatusBadge } from '../../components/ui-kit';
import {
  dateParts,
  formatScore,
  initials,
  errorText,
  type ExportType,
  type GradingService,
  type StudentRow,
} from './model';
import GradeDrawer from './GradeDrawer';
import './submissions.css';

const submissionFilters = {
  all: 'Tất cả bài nộp',
  sent: 'Đã nộp',
  missing: 'Chưa nộp',
  onTime: 'Đúng hạn',
  late: 'Nộp trễ',
};
const gradeFilters = {
  all: 'Tất cả điểm',
  ungraded: 'Chưa chấm',
  graded: 'Đã chấm',
  DRAFT: 'Bản nháp',
  PUBLISHED: 'Đã công bố',
};
const clean = (s: string) =>
  s
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replaceAll('đ', 'd')
    .trim();
export default function Submissions({
  assignment: a,
  initialRows,
  service,
  back,
}: {
  assignment: AssignmentDetailDto;
  initialRows: StudentRow[];
  service: GradingService;
  back: string;
}) {
  const [rows, changeRows] = useState(() =>
    initialRows.map((r) => ({
      ...r,
      submissions: [...r.submissions].sort((x, y) => y.attemptNo - x.attemptNo),
    })),
  );
  const [q, search] = useState('');
  const [filter, filterBy] = useState('all');
  const [grade, filterGrade] = useState('all');
  const [page, go] = useState(1);
  const [selected, select] = useState<number>();
  const [busy, setBusy] = useState<ExportType>();
  const [error, setError] = useState('');
  useEffect(() => {
    window.scrollTo(0, 0);
  }, []);
  const student = rows.find((r) => r.studentId === selected);
  const [title, subtitle] = a.title.split(' — ');
  const sent = rows.filter((r) => r.submissions.length);
  const stats = [
    { key: 'all', label: 'Tổng sinh viên', Icon: Users, n: rows.length },
    { key: 'sent', label: 'Đã nộp', Icon: CircleCheck, n: sent.length },
    {
      key: 'missing',
      label: 'Chưa nộp',
      Icon: Clock3,
      n: rows.length - sent.length,
    },
    {
      key: 'graded',
      label: 'Đã chấm',
      Icon: ClipboardCheck,
      n: sent.filter((r) => r.submissions[0].grade).length,
    },
  ];
  function quick(key: string) {
    search('');
    filterBy(key === 'graded' ? 'all' : key);
    filterGrade(key === 'graded' ? 'graded' : 'all');
    go(1);
  }
  const shown = rows.filter((r) => {
    const s = r.submissions[0];
    if (!clean(r.fullName + ' ' + r.studentCode).includes(clean(q)))
      return false;
    if (
      filter !== 'all' &&
      filter !== (s ? (s.isLate ? 'late' : 'onTime') : 'missing') &&
      !(filter === 'sent' && s)
    )
      return false;
    return (
      grade === 'all' ||
      (!!s &&
        (grade === 'graded'
          ? !!s.grade
          : grade === (s.grade?.status ?? 'ungraded')))
    );
  });
  const pages = Math.ceil(shown.length / 10),
    current = Math.min(page, pages || 1),
    start = (current - 1) * 10;
  function update(id: number, value: GradeDto) {
    changeRows((old) =>
      old.map((r) =>
        r.studentId !== selected
          ? r
          : {
              ...r,
              submissions: r.submissions.map((s) =>
                s.submissionId === id ? { ...s, grade: value } : s,
              ),
            },
      ),
    );
  }
  async function exportAll(type: ExportType) {
    if (busy) return;
    setBusy(type);
    setError('');
    try {
      await service.exportAll(type, rows);
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(undefined);
    }
  }
  return (
    <article className="grading">
      <Link className="return-list" to={back}>
        <ArrowLeft size={16} />
        Quay lại lớp học
      </Link>
      <header className="panel grading-header">
        <span className="grading-icon">
          <ClipboardList size={26} />
        </span>
        <div>
          <h1>{title}</h1>
          <p>{subtitle}</p>
          <div className="grading-meta">
            <BookOpen size={15} />
            {a.className}
            <i />
            <Clock3 size={15} />
            {dateParts(a.dueAt).reverse().join(', ')}
          </div>
        </div>
        <div className="grade-buttons">
          <button
            disabled={!!busy || !rows.length}
            onClick={() => exportAll('grades')}
          >
            <FileSpreadsheet size={17} />
            {busy === 'grades' ? 'Đang xuất…' : 'Xuất CSV'}
          </button>
          <button
            className="primary"
            disabled={!!busy || !sent.length}
            onClick={() => exportAll('files')}
          >
            <Download size={17} />
            {busy === 'files' ? 'Đang tải…' : 'Tải ZIP'}
          </button>
        </div>
      </header>
      {error && <p role="alert">{error}</p>}
      <div className="grading-stats">
        {stats.map(({ key, label, Icon, n }) => (
          <button
            key={key}
            className={'panel stat ' + key}
            aria-pressed={
              !q &&
              (key === 'graded'
                ? grade === key && filter === 'all'
                : filter === key && grade === 'all')
            }
            onClick={() => quick(key)}
          >
            <span className="grading-icon">
              <Icon size={21} />
            </span>
            <span>
              {label}
              <strong>{n}</strong>
            </span>
          </button>
        ))}
      </div>
      <div className="grading-filters">
        <label>
          <Search size={17} />
          <input
            type="search"
            aria-label="Tìm sinh viên"
            placeholder="Tìm tên hoặc mã sinh viên…"
            value={q}
            onChange={(e) => {
              search(e.target.value);
              go(1);
            }}
          />
        </label>
        <Dropdown
          label="Trạng thái nộp"
          options={submissionFilters}
          value={filter}
          onChange={(v) => {
            filterBy(v);
            go(1);
          }}
        />
        <Dropdown
          label="Chấm điểm"
          options={gradeFilters}
          value={grade}
          onChange={(v) => {
            filterGrade(v);
            go(1);
          }}
        />
      </div>
      <div className="panel grade-table">
        <div className="grade-row grade-labels">
          <span>Sinh viên</span>
          <span>Lần nộp</span>
          <span>Thời gian</span>
          <span>Bài nộp</span>
          <span>Điểm</span>
        </div>
        {shown.slice(start, start + 10).map((r) => {
          const s = r.submissions[0],
            g = s?.grade;
          const [day, time] = s ? dateParts(s.submittedAt) : [];
          return (
            <button
              className="grade-row"
              key={r.studentId}
              aria-haspopup="dialog"
              data-selected={r.studentId === selected}
              onClick={() => select(r.studentId)}
            >
              <span className="student-name">
                <span className={'avatar c' + (10 + ((r.studentId - 1) % 3))}>
                  {initials(r.fullName)}
                </span>
                <span>
                  <strong>{r.fullName}</strong>
                  <small>{r.studentCode}</small>
                </span>
              </span>
              <code>
                {s ? '#' + String(s.attemptNo).padStart(2, '0') : '—'}
              </code>
              <span>
                {day || '—'}
                <small>{time}</small>
              </span>
              {s ? (
                <StatusBadge tone={s.isLate ? 'amber' : 'green'}>
                  {s.isLate ? 'Nộp trễ' : 'Đúng hạn'}
                </StatusBadge>
              ) : (
                <span className="badge neutral">Chưa nộp</span>
              )}
              <span>
                {g ? (
                  <>
                    <strong>{formatScore(g.score)}</strong> / 10
                    <small className={g.status}>{gradeFilters[g.status]}</small>
                  </>
                ) : s ? (
                  <small>Chưa chấm</small>
                ) : (
                  '—'
                )}
              </span>
              <ChevronRight size={16} />
            </button>
          );
        })}
        {!shown.length ? (
          <EmptyState>
            {rows.length ? (
              <>
                Không tìm thấy sinh viên.{' '}
                <button className="underline" onClick={() => quick('all')}>
                  Xóa bộ lọc
                </button>
              </>
            ) : (
              'Lớp chưa có sinh viên.'
            )}
          </EmptyState>
        ) : (
          <footer>
            Hiển thị {start + 1}–{Math.min(start + 10, shown.length)} trong{' '}
            {shown.length} sinh viên
            <nav aria-label="Trang bài nộp">
              <button
                aria-label="Trang trước"
                disabled={current === 1}
                onClick={() => go(current - 1)}
              >
                <ChevronLeft size={16} />
              </button>
              {Array.from({ length: pages }, (_, i) => (
                <button
                  key={i}
                  aria-current={i + 1 === current ? 'page' : undefined}
                  onClick={() => go(i + 1)}
                >
                  {i + 1}
                </button>
              ))}
              <button
                aria-label="Trang sau"
                disabled={current === pages}
                onClick={() => go(current + 1)}
              >
                <ChevronRight size={16} />
              </button>
            </nav>
          </footer>
        )}
      </div>
      {student && (
        <GradeDrawer
          student={student}
          assignment={a}
          service={service}
          update={update}
          close={() => select(undefined)}
        />
      )}
    </article>
  );
}
