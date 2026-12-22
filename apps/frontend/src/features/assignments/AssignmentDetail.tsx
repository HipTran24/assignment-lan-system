import './detail.css';

import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Link, useNavigate, useLocation } from 'react-router-dom';
import {
  X,
  UserRound,
  BookOpen,
  ClipboardList,
  Download,
  LockKeyhole,
  History as HistoryIcon,
  Clock3,
  Upload,
  ChevronDown,
  Copy,
  FileText,
  CheckCircle2,
} from 'lucide-react';
import { type AssignmentDetailDto, type SubmissionDto } from '../../mocks';
import { StatusBadge, StatCard, EmptyState } from '../../components/ui-kit';

const date = (value: string) =>
  new Date(value)
    .toLocaleString('vi-VN', {
      day: '2-digit',
      month: '2-digit',
      year: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
      timeZone: 'Asia/Ho_Chi_Minh',
    })
    .replace(' ', ', ');
const size = (n: number) =>
  n >= 1048576
    ? (n / 1048576).toFixed(2) + ' MiB'
    : Math.ceil(n / 1024) + ' KiB';

function Resubmit({
  title,
  onDismiss,
  children,
}: {
  title: string;
  onDismiss: () => void;
  children: ReactNode;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const modal = ref.current!;
    modal.showModal();
    return () => modal.close();
  }, []);
  return (
    <dialog
      ref={ref}
      className="panel resubmit"
      aria-labelledby="resubmit-title"
      onCancel={onDismiss}
    >
      <header>
        <h2 id="resubmit-title">Nộp lại bài tập</h2>
        <button aria-label="Đóng cửa sổ" onClick={onDismiss}>
          <X size={20} />
        </button>
      </header>
      <p>{title}</p>
      <hr />
      {children}
    </dialog>
  );
}
function History({ items, title }: { items: SubmissionDto[]; title: string }) {
  const ref = useRef<HTMLDialogElement>(null);
  const navigate = useNavigate();
  const { search } = useLocation();
  const close = () => navigate({ search, hash: '' }, { replace: true });
  useEffect(() => {
    const dialog = ref.current!;
    dialog.showModal();
    return () => dialog.close();
  }, []);
  const [message, setMessage] = useState('');
  async function copy(value: string) {
    try {
      await navigator.clipboard.writeText(value);
      setMessage('Đã sao chép SHA-256.');
    } catch {
      setMessage('Không thể sao chép tự động. Hãy chọn mã bên dưới.');
    }
  }
  return (
    <dialog
      className="history"
      ref={ref}
      aria-labelledby="history-title"
      onCancel={(e) => {
        e.preventDefault();
        close();
      }}
      onClick={(e) => {
        if (
          e.target === e.currentTarget &&
          e.clientX < e.currentTarget.getBoundingClientRect().left
        )
          close();
      }}
    >
      <header>
        <h2 id="history-title">Lịch sử nộp bài</h2>
        <button aria-label="Đóng lịch sử" onClick={close}>
          <X size={20} />
        </button>
      </header>
      <p>
        {title} · {items.length} phiên bản
      </p>

      {!items.length ? (
        <EmptyState>Chưa có lần nộp nào.</EmptyState>
      ) : (
        <>
          {items.map((s, i) => (
            <details key={s.submissionId} open={i === 0}>
              <summary className="attempt">
                <code>Lần nộp #{s.attemptNo}</code>
                <span>{date(s.submittedAt)}</span>
                <span>
                  {size(s.files.reduce((n, f) => n + f.sizeBytes, 0))}
                </span>
                <StatusBadge tone={s.isLate ? 'amber' : 'green'}>
                  {s.isLate ? 'Nộp trễ' : 'Đúng hạn'}
                </StatusBadge>
                <ChevronDown size={17} />
              </summary>
              {s.files.map((f) => (
                <div className="version" key={f.fileId}>
                  <FileText size={18} />
                  <div>
                    <a href={f.downloadUrl} download={f.originalName}>
                      {f.originalName}
                    </a>
                    <code title={f.sha256}>
                      SHA-256 · {f.sha256.slice(0, 12)}…
                    </code>
                    {message.startsWith('Không') && <code>{f.sha256}</code>}
                  </div>
                  <button
                    aria-label={'Sao chép SHA-256 ' + f.originalName}
                    onClick={() => copy(f.sha256)}
                  >
                    <Copy size={16} />
                  </button>
                </div>
              ))}
            </details>
          ))}
          <p role="status">{message}</p>
        </>
      )}
    </dialog>
  );
}

export default function AssignmentDetail({
  assignment: a,
  student,
  items,
  course,
  late,
  closed,
  countdown,
  backToClass,
  renderUpload,
}: {
  assignment: AssignmentDetailDto;
  student: boolean;
  items: SubmissionDto[];
  course?: { teacherName: string; memberCount: number };
  late: boolean;
  closed: boolean;
  countdown: ReactNode;
  backToClass?: string;
  renderUpload?: (onDismiss?: () => void) => ReactNode;
}) {
  useEffect(() => {
    window.scrollTo(0, 0);
  }, [a.assignmentId]);

  const [editing, setEditing] = useState(false);
  const { hash, search } = useLocation();

  useEffect(() => {
    if (hash === '#resources')
      document.getElementById('resources')?.scrollIntoView();
    else if (hash === '#assignment') window.scrollTo(0, 0);
  }, [hash]);
  const params = new URLSearchParams(search);
  const fromClass =
    !!backToClass || params.get('fromClass') === String(a.classId);
  const back =
    backToClass ??
    (fromClass
      ? '/classes/' +
        a.classId +
        '?role=' +
        (student ? 'STUDENT' : 'TEACHER') +
        (params.has('archived') ? '&state=archived' : '')
      : '/assignments' + search);
  const latest = items[0];
  const grade = latest?.grade?.status === 'PUBLISHED' ? latest.grade : null;

  const [heading, ...subtitle] = a.title.split(' — ');

  const dismiss = () => setEditing(false);
  const uploader = renderUpload?.(latest ? dismiss : undefined);
  return (
    <article className="detail">
      <Link className="return-list" to={back}>
        {fromClass ? '← Quay lại lớp học' : '← Quay lại danh sách'}
      </Link>
      <header className="panel overview">
        <div className="assignment-icon">
          <ClipboardList size={26} />
        </div>
        <h1>{heading}</h1>
        <StatusBadge tone={closed ? 'red' : late ? 'amber' : 'green'}>
          {a.status === 'DRAFT'
            ? 'Bản nháp'
            : a.status === 'ARCHIVED'
              ? 'Đã lưu trữ'
              : a.isLocked
                ? 'Đã khóa'
                : closed
                  ? 'Đã đóng'
                  : late
                    ? 'Nhận bài trễ'
                    : 'Còn hạn'}
        </StatusBadge>
        <div className="topic">{subtitle.join(' — ')}</div>
        <div className="facts">
          <span>
            <BookOpen size={15} />
            {a.className}
          </span>
          <span>
            <UserRound size={15} />
            {course?.teacherName}
          </span>
        </div>
      </header>
      {student && hash === '#history' && (
        <History items={items} title={heading} />
      )}
      <div className="columns">
        <div className="stack">
          <section className="panel brief">
            <h2>Nội dung bài tập</h2>
            <p>{a.description}</p>
            <div id="resources">
              {a.files.length > 0 && (
                <>
                  <hr />
                  <h3>
                    Tệp đính kèm <span>{a.files.length}</span>
                  </h3>
                  {a.files.map((f) => (
                    <a
                      key={f.fileId}
                      className="resource"
                      href={f.downloadUrl}
                      download={f.originalName}
                      title="Tải xuống"
                    >
                      <b
                        data-ext={f.originalName
                          .split('.')
                          .pop()
                          ?.toLowerCase()}
                      >
                        {f.originalName.split('.').pop()?.toUpperCase()}
                      </b>
                      <span>
                        <strong>{f.originalName}</strong>
                        <small>{size(f.sizeBytes)}</small>
                      </span>
                      <Download size={18} />
                    </a>
                  ))}
                </>
              )}
            </div>
          </section>
          {grade && (
            <section className="panel evaluation">
              <header>
                <h2>Kết quả đánh giá</h2>
                <StatusBadge tone="blue">Đã công bố</StatusBadge>
              </header>
              <div className="feedback">
                <div className="points">
                  <strong>{grade.score.toLocaleString('vi-VN')}</strong>/ 10
                </div>
                <div>
                  <h3>Nhận xét của giảng viên</h3>
                  <p>{grade.feedback || 'Chưa có nhận xét.'}</p>
                </div>
              </div>
            </section>
          )}
        </div>
        {student ? (
          <section className="panel work">
            <h2>Bài làm của bạn</h2>
            {latest ? (
              <div className={'submitted' + (latest.isLate ? ' delayed' : '')}>
                <CheckCircle2 size={17} />
                {latest.isLate ? 'Đã nộp trễ' : 'Đã nộp đúng hạn'}
              </div>
            ) : (
              <StatusBadge tone="amber">Chưa nộp</StatusBadge>
            )}
            <hr />
            <h3 className="due">
              <Clock3 size={16} />
              Hạn nộp
            </h3>
            <p>{date(a.dueAt)}</p>
            {closed ? (
              <div className="locked">
                <LockKeyhole size={18} />
                <div>
                  <strong>
                    {a.isLocked ? 'Bài tập đã khóa' : 'Bài tập đã đóng'}
                  </strong>
                  <small>Không thể nộp thêm.</small>
                </div>
              </div>
            ) : (
              <>
                {late && a.lateUntil && (
                  <small>Nhận bài trễ đến {date(a.lateUntil)}</small>
                )}
                {countdown}
              </>
            )}
            {latest && (
              <>
                <h3>Tệp đã nộp ({latest.files.length})</h3>
                {latest.files.map((f) => (
                  <a
                    className="submitted-file"
                    key={f.fileId}
                    href={f.downloadUrl}
                    download={f.originalName}
                    title="Tải xuống"
                  >
                    <FileText size={17} />
                    <span>
                      {f.originalName}
                      <small>{size(f.sizeBytes)}</small>
                    </span>
                    <Download size={16} />
                  </a>
                ))}
                <small className="timestamp">
                  Lần {latest.attemptNo} · {date(latest.submittedAt)}
                </small>
              </>
            )}
            {!closed &&
              (!renderUpload ? (
                <small role="status">
                  Chức năng nộp tệp đang chờ tích hợp.
                </small>
              ) : latest ? (
                <button
                  className="primary"
                  aria-haspopup="dialog"
                  onClick={() => setEditing(true)}
                >
                  <Upload size={17} />
                  Nộp lại
                </button>
              ) : (
                uploader
              ))}
            {latest && (
              <Link
                replace
                className="history-link"
                to={{ search, hash: '#history' }}
              >
                <HistoryIcon size={16} />
                Xem lịch sử nộp ({items.length})
              </Link>
            )}
          </section>
        ) : (
          <StatCard title="Thông tin lớp">
            <StatusBadge tone="blue">
              {a.status === 'DRAFT'
                ? 'Bản nháp'
                : a.status === 'ARCHIVED'
                  ? 'Đã lưu trữ'
                  : 'Đã công bố'}
            </StatusBadge>
            <h3>{course?.teacherName}</h3>
            <p>{course?.memberCount} sinh viên</p>
            <h3>Định dạng được phép</h3>
            <p>{a.allowedExtensions.join(', ').toUpperCase()}</p>
            <h3>Hạn nộp</h3>
            <p>{date(a.dueAt)}</p>
            {a.lateUntil && (
              <>
                <h3>Hạn nhận bài trễ</h3>
                <p>{date(a.lateUntil)}</p>
              </>
            )}
            {a.status !== 'DRAFT' && (
              <>
                <hr />
                <Link
                  to={`/assignments/${a.assignmentId}/submissions`}
                  className="primary mt-2 inline-flex h-10 w-full items-center justify-center gap-2 rounded-lg px-4 text-sm font-medium"
                >
                  <ClipboardList size={16} aria-hidden="true" />
                  Quản lý bài nộp
                </Link>
              </>
            )}
          </StatCard>
        )}
      </div>
      {student && editing && latest && !closed && (
        <Resubmit title={heading} onDismiss={dismiss}>
          {uploader}
        </Resubmit>
      )}
    </article>
  );
}
