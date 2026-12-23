import './detail.css';

import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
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
  Eye,
  EyeOff,
  ExternalLink,
  Maximize2,
} from 'lucide-react';
import {
  type AssignmentDetailDto,
  type AssignmentFileDto,
  type SubmissionDto,
} from '../../mocks';
import { StatusBadge, StatCard, EmptyState } from '../../components/ui-kit';
import { parseDocxBuffer, type DocxBlock } from '../../utils/docxPreview';

type PreviewKind = 'pdf' | 'image' | 'docx' | 'text' | 'none';

const IMAGE_EXTENSIONS = new Set(['png', 'jpg', 'jpeg', 'gif', 'webp']);
const TEXT_EXTENSIONS = new Set([
  'txt',
  'md',
  'csv',
  'log',
  'java',
  'py',
  'c',
  'cpp',
  'h',
  'hpp',
  'cs',
  'js',
  'ts',
  'tsx',
  'jsx',
  'sql',
  'json',
  'xml',
  'yml',
  'yaml',
  'sh',
  'ps1',
  'properties',
]);

function getExtension(filename: string): string {
  const parts = filename.split('.');
  return parts.length > 1 ? (parts.pop() ?? '').trim().toLowerCase() : '';
}

function getPreviewKind(filename: string): PreviewKind {
  const ext = getExtension(filename);
  if (ext === 'pdf') return 'pdf';
  if (IMAGE_EXTENSIONS.has(ext)) return 'image';
  if (ext === 'docx') return 'docx';
  if (TEXT_EXTENSIONS.has(ext)) return 'text';
  return 'none';
}

function buildInlineUrl(downloadUrl: string): string {
  if (!downloadUrl || downloadUrl === '#') return downloadUrl;
  const sep = downloadUrl.includes('?') ? '&' : '?';
  return `${downloadUrl}${sep}inline=true`;
}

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

function PromptFilePreviewContent({
  file,
  expanded = false,
}: {
  file: AssignmentFileDto;
  expanded?: boolean;
}) {
  const kind = getPreviewKind(file.originalName);
  const inlineUrl = buildInlineUrl(file.downloadUrl);
  const isMockUrl = !file.downloadUrl || file.downloadUrl === '#';

  const [loadingContent, setLoadingContent] = useState(false);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [textContent, setTextContent] = useState<string>('');
  const [docxBlocks, setDocxBlocks] = useState<DocxBlock[]>([]);

  useEffect(() => {
    if (isMockUrl || (kind !== 'text' && kind !== 'docx')) {
      setLoadingContent(false);
      setLoadError(null);
      setTextContent('');
      setDocxBlocks([]);
      return;
    }

    let cancelled = false;
    setLoadingContent(true);
    setLoadError(null);

    const targetUrl = kind === 'text' ? inlineUrl : file.downloadUrl;
    fetch(targetUrl, { credentials: 'include' })
      .then(async (res) => {
        if (!res.ok) {
          throw new Error(`Không thể tải nội dung đề bài (HTTP ${res.status}).`);
        }
        if (kind === 'text') {
          const txt = await res.text();
          if (!cancelled) {
            setTextContent(
              txt.length > 200_000
                ? txt.slice(0, 200_000) + '\n\n… (Nội dung quá dài, vui lòng tải tệp để xem đầy đủ)'
                : txt,
            );
          }
        } else {
          const buf = await res.arrayBuffer();
          const blocks = parseDocxBuffer(buf);
          if (!cancelled) {
            setDocxBlocks(blocks);
          }
        }
      })
      .catch((err: unknown) => {
        if (!cancelled) {
          setLoadError(
            err instanceof Error
              ? err.message
              : 'Không thể hiển thị trực tiếp tệp này.',
          );
        }
      })
      .finally(() => {
        if (!cancelled) {
          setLoadingContent(false);
        }
      });

    return () => {
      cancelled = true;
    };
  }, [file.fileId, file.downloadUrl, inlineUrl, isMockUrl, kind]);

  if (isMockUrl) {
    return (
      <div className="prompt-preview-fallback">
        <FileText size={28} />
        <p>Chế độ xem mẫu: tệp {file.originalName} sẽ hiển thị trực tiếp tại đây trên máy chủ thật.</p>
      </div>
    );
  }

  if (kind === 'pdf') {
    return (
      <iframe
        key={file.fileId}
        src={`${inlineUrl}#view=FitH`}
        title={`Xem trực tiếp đề bài ${file.originalName}`}
        className={
          expanded
            ? 'prompt-preview-iframe prompt-preview-iframe--expanded'
            : 'prompt-preview-iframe'
        }
      />
    );
  }

  if (kind === 'image') {
    return (
      <div className="prompt-preview-image-wrap">
        <img
          src={inlineUrl}
          alt={file.originalName}
          className={
            expanded
              ? 'prompt-preview-image prompt-preview-image--expanded'
              : 'prompt-preview-image'
          }
        />
      </div>
    );
  }

  if (kind === 'text' || kind === 'docx') {
    if (loadingContent) {
      return (
        <div className="prompt-preview-fallback">
          <p>Đang tải nội dung đề bài…</p>
        </div>
      );
    }
    if (loadError) {
      return (
        <div className="prompt-preview-fallback">
          <p>{loadError}</p>
          <a
            href={file.downloadUrl}
            download={file.originalName}
            className="prompt-preview-btn"
          >
            <Download size={15} />
            Tải tệp về máy
          </a>
        </div>
      );
    }

    if (kind === 'text') {
      return (
        <pre
          className={
            expanded
              ? 'prompt-preview-text prompt-preview-text--expanded'
              : 'prompt-preview-text'
          }
        >
          {textContent || '(Tệp trống)'}
        </pre>
      );
    }

    return (
      <div
        className={
          expanded
            ? 'prompt-preview-docx prompt-preview-docx--expanded'
            : 'prompt-preview-docx'
        }
      >
        {docxBlocks.length === 0 ? (
          <p className="text-sm text-[var(--color-text-muted)]">
            Không trích xuất được văn bản từ tệp này. Bạn có thể bấm Tải về để mở bằng Word.
          </p>
        ) : (
          docxBlocks.map((block, idx) =>
            block.kind === 'paragraph' ? (
              block.heading ? (
                <h4 key={idx} className="prompt-docx-heading">
                  {block.text}
                </h4>
              ) : (
                <p key={idx} className="prompt-docx-paragraph">
                  {block.text}
                </p>
              )
            ) : (
              <div key={idx} className="prompt-docx-table-wrap">
                <table className="prompt-docx-table">
                  <tbody>
                    {block.rows.map((row, rIdx) => (
                      <tr key={rIdx}>
                        {row.map((cell, cIdx) => (
                          <td key={cIdx}>{cell}</td>
                        ))}
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ),
          )
        )}
      </div>
    );
  }

  return (
    <div className="prompt-preview-fallback">
      <FileText size={28} />
      <p>
        Định dạng <strong>.{getExtension(file.originalName).toUpperCase()}</strong> là tệp nén/nhị phân nên không hiển thị trực tiếp.
      </p>
      <a
        href={file.downloadUrl}
        download={file.originalName}
        className="prompt-preview-btn"
      >
        <Download size={15} />
        Tải xuống {file.originalName}
      </a>
    </div>
  );
}

function ExpandedPreviewDialog({
  file,
  onClose,
}: {
  file: AssignmentFileDto;
  onClose: () => void;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const kind = getPreviewKind(file.originalName);
  const inlineUrl = buildInlineUrl(file.downloadUrl);

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (!dialog.open) dialog.showModal();
    return () => {
      if (dialog.open) dialog.close();
    };
  }, []);

  return (
    <dialog
      ref={ref}
      className="panel prompt-fullscreen-dialog"
      aria-labelledby="expanded-prompt-title"
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      onClick={(e) => {
        if (e.target === e.currentTarget) {
          onClose();
        }
      }}
    >
      <div className="prompt-viewer-toolbar">
        <div className="prompt-viewer-title">
          <FileText size={16} />
          <strong id="expanded-prompt-title">{file.originalName}</strong>
          <small>{size(file.sizeBytes)}</small>
        </div>
        <div className="prompt-viewer-actions">
          {(kind === 'pdf' || kind === 'image' || kind === 'text') &&
            file.downloadUrl !== '#' && (
              <a
                href={inlineUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="prompt-toolbar-btn"
              >
                <ExternalLink size={14} />
                Mở tab mới
              </a>
            )}
          <a
            href={file.downloadUrl}
            download={file.originalName}
            className="prompt-toolbar-btn"
          >
            <Download size={14} />
            Tải về
          </a>
          <button
            type="button"
            onClick={onClose}
            aria-label="Đóng khung phóng to"
            className="prompt-toolbar-btn"
          >
            <X size={15} />
            Đóng
          </button>
        </div>
      </div>
      <PromptFilePreviewContent file={file} expanded />
    </dialog>
  );
}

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
  const defaultPreviewFile = useMemo(
    () =>
      a.files.find((f) => getPreviewKind(f.originalName) !== 'none') ?? null,
    [a.files],
  );

  const [activePreviewFileId, setActivePreviewFileId] = useState<number | null>(
    () => defaultPreviewFile?.fileId ?? null,
  );
  const [expandedPreview, setExpandedPreview] = useState(false);

  useEffect(() => {
    window.scrollTo(0, 0);
  }, [a.assignmentId]);

  useEffect(() => {
    setActivePreviewFileId(defaultPreviewFile?.fileId ?? null);
    setExpandedPreview(false);
  }, [a.assignmentId, defaultPreviewFile?.fileId]);

  const activePreviewFile = useMemo(
    () => a.files.find((f) => f.fileId === activePreviewFileId) ?? null,
    [a.files, activePreviewFileId],
  );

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
                  {a.files.map((f) => {
                    const ext = getExtension(f.originalName);
                    const previewable = getPreviewKind(f.originalName) !== 'none';
                    const isViewing = activePreviewFile?.fileId === f.fileId;
                    return (
                      <div
                        key={f.fileId}
                        className={
                          'resource' + (isViewing ? ' resource--active' : '')
                        }
                        onClick={() => {
                          if (previewable) {
                            setActivePreviewFileId((prev) =>
                              prev === f.fileId ? prev : f.fileId,
                            );
                          }
                        }}
                      >
                        <b data-ext={ext}>{ext.toUpperCase() || 'FILE'}</b>
                        <span className="resource-meta">
                          <strong>{f.originalName}</strong>
                          <small>{size(f.sizeBytes)}</small>
                        </span>
                        <div
                          className="resource-actions"
                          onClick={(e) => e.stopPropagation()}
                        >
                          {previewable && (
                            <button
                              type="button"
                              className="prompt-toolbar-btn"
                              onClick={() =>
                                setActivePreviewFileId((prev) =>
                                  prev === f.fileId ? null : f.fileId,
                                )
                              }
                            >
                              {isViewing ? (
                                <>
                                  <EyeOff size={14} />
                                  Ẩn đề
                                </>
                              ) : (
                                <>
                                  <Eye size={14} />
                                  Xem đề
                                </>
                              )}
                            </button>
                          )}
                          <a
                            href={f.downloadUrl}
                            download={f.originalName}
                            className="prompt-toolbar-btn"
                            title={`Tải xuống ${f.originalName}`}
                          >
                            <Download size={14} />
                            Tải về
                          </a>
                        </div>
                      </div>
                    );
                  })}

                  {activePreviewFile && (
                    <div className="prompt-viewer">
                      <div className="prompt-viewer-toolbar">
                        <div className="prompt-viewer-title">
                          <FileText size={16} />
                          <strong>{activePreviewFile.originalName}</strong>
                          <small>{size(activePreviewFile.sizeBytes)}</small>
                        </div>
                        <div className="prompt-viewer-actions">
                          <button
                            type="button"
                            onClick={() => setExpandedPreview(true)}
                            className="prompt-toolbar-btn"
                          >
                            <Maximize2 size={14} />
                            Phóng to
                          </button>
                          {(getPreviewKind(activePreviewFile.originalName) ===
                            'pdf' ||
                            getPreviewKind(activePreviewFile.originalName) ===
                              'image' ||
                            getPreviewKind(activePreviewFile.originalName) ===
                              'text') &&
                            activePreviewFile.downloadUrl !== '#' && (
                              <a
                                href={buildInlineUrl(
                                  activePreviewFile.downloadUrl,
                                )}
                                target="_blank"
                                rel="noopener noreferrer"
                                className="prompt-toolbar-btn"
                              >
                                <ExternalLink size={14} />
                                Mở tab mới
                              </a>
                            )}
                        </div>
                      </div>
                      <PromptFilePreviewContent file={activePreviewFile} />
                    </div>
                  )}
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
      {expandedPreview && activePreviewFile && (
        <ExpandedPreviewDialog
          file={activePreviewFile}
          onClose={() => setExpandedPreview(false)}
        />
      )}
      {student && editing && latest && !closed && (
        <Resubmit title={heading} onDismiss={dismiss}>
          {uploader}
        </Resubmit>
      )}
    </article>
  );
}
