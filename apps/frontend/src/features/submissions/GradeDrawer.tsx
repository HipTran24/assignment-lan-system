import { useEffect, useRef, useState, type ReactNode } from 'react';
import {
  X,
  Copy,
  Download,
  RotateCcw,
  ClipboardList,
  Clock3,
} from 'lucide-react';
import type { AssignmentDetailDto, GradeDto, SubmissionDto } from '../../mocks';
import { StatusBadge } from '../../components/ui-kit';
import Dropdown from '../../components/ui-kit/Dropdown';
import {
  dateParts,
  formatScore,
  initials,
  errorText,
  type GradingService,
  type StudentRow,
} from './model';

function Modal({
  title,
  close,
  children,
}: {
  title: string;
  close: () => void;
  children: ReactNode;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const d = ref.current!;
    d.showModal();
    return () => d.close();
  }, []);
  return (
    <dialog
      className="panel grade-modal"
      aria-label={title}
      ref={ref}
      onCancel={(e) => {
        e.preventDefault();
        close();
      }}
    >
      <header>
        <h2>{title}</h2>
        <button aria-label="Đóng hộp thoại" onClick={close}>
          <X size={19} />
        </button>
      </header>
      {children}
    </dialog>
  );
}
function Files({ attempt: s }: { attempt: SubmissionDto }) {
  const [message, show] = useState('');
  async function copy(hash: string) {
    try {
      await navigator.clipboard.writeText(hash);
      show('Đã sao chép SHA-256.');
    } catch {
      show(hash);
    }
  }
  return (
    <>
      <h3>Tệp đã nộp ({s.files.length})</h3>
      {s.files.map((f) => (
        <div className="grade-file" key={f.fileId}>
          <b data-ext={f.originalName.split('.').pop()?.toLowerCase()}>
            {f.originalName.split('.').pop()?.toUpperCase()}
          </b>
          <div>
            <strong>{f.originalName}</strong>
            <small>
              {f.sizeBytes >= 1048576
                ? (f.sizeBytes / 1048576).toFixed(2) + ' MiB'
                : Math.ceil(f.sizeBytes / 1024) + ' KiB'}
            </small>
            <code>SHA-256: {f.sha256.slice(0, 12)}…</code>
          </div>
          <div>
            <a
              download={f.originalName}
              href={f.downloadUrl}
              aria-label={'Tải ' + f.originalName}
            >
              <Download size={16} />
            </a>
            <button
              aria-label={'Sao chép SHA-256 ' + f.originalName}
              onClick={() => copy(f.sha256)}
            >
              <Copy size={15} />
            </button>
          </div>
        </div>
      ))}
      <small role="status">{message}</small>
    </>
  );
}

export default function GradeDrawer({
  student: r,
  assignment: a,
  service,
  close,
  update,
}: {
  student: StudentRow;
  assignment: AssignmentDetailDto;
  service: GradingService;
  close: () => void;
  update: (id: number, g: GradeDto) => void;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const [index, setIndex] = useState(0);
  const s = r.submissions[index];
  const g = s?.grade;
  const published = g?.status === 'PUBLISHED';
  const [value, setValue] = useState(g ? formatScore(g.score) : '');
  const [feedback, setFeedback] = useState(g?.feedback ?? '');
  const [modal, setModal] = useState<'publish' | 'revision' | 'discard' | null>(
    null,
  );
  const [next, setNext] = useState<number | null>(null);
  const [busy, wait] = useState(false);
  const [error, fail] = useState('');
  const [message, show] = useState('');
  const [revision, setRevision] = useState('');
  const [reason, setReason] = useState('');
  const title = a.title.split(' — ')[0];
  const score = Number(value.replace(',', '.'));
  const valid =
    /^\d{1,2}([.,]\d{1,2})?$/.test(value) && score >= 0 && score <= 10;
  const dirty =
    value !== (g ? formatScore(g.score) : '') ||
    feedback !== (g?.feedback ?? '');
  useEffect(() => {
    const d = ref.current!;
    d.showModal();
    return () => d.close();
  }, []);
  function move(to: number | null, discard = false) {
    if (busy) return;
    if (dirty && !discard) {
      setNext(to);
      setModal('discard');
      return;
    }
    if (to === null) {
      close();
      return;
    }
    const grade = r.submissions[to].grade;
    setIndex(to);
    setValue(grade ? formatScore(grade.score) : '');
    setFeedback(grade?.feedback ?? '');
    setModal(null);
    show('');
    fail('');
  }
  async function save(publish: boolean) {
    if (!valid || busy || !s || published) return;
    setModal(null);
    wait(true);
    fail('');
    show('');
    const input = { score, feedback };
    let saved = false;
    try {
      if (!g || dirty) {
        await service.save(s.submissionId, input);
        update(s.submissionId, {
          ...input,
          status: 'DRAFT',
          publishedAt: null,
        });
        setValue(formatScore(score));
        saved = true;
      }
      if (publish) {
        await service.publish(s.submissionId);
        update(s.submissionId, {
          ...input,
          status: 'PUBLISHED',
          publishedAt: new Date().toISOString(),
        });
      }
      show(publish ? 'Đã công bố điểm.' : 'Đã lưu nháp.');
    } catch (e) {
      fail(
        (saved ? 'Đã lưu nháp. Công bố chưa thành công. ' : '') + errorText(e),
      );
    } finally {
      wait(false);
    }
  }
  return (
    <dialog
      className="grade-drawer"
      ref={ref}
      aria-label={s ? 'Chấm điểm' : 'Chi tiết bài nộp'}
      onCancel={(e) => {
        e.preventDefault();
        move(null);
      }}
      onClick={(e) => {
        if (
          e.target === e.currentTarget &&
          e.clientX < e.currentTarget.getBoundingClientRect().left
        )
          move(null);
      }}
    >
      <header>
        <div>
          <h2>{s ? 'Chấm điểm' : 'Chi tiết bài nộp'}</h2>
          <p>{title}</p>
        </div>
        <button
          disabled={busy}
          aria-label="Đóng ngăn chấm điểm"
          onClick={() => move(null)}
        >
          <X size={21} />
        </button>
      </header>
      <div className="grade-body">
        <div className="student-name">
          <span className={'avatar c' + (10 + ((r.studentId - 1) % 3))}>
            {initials(r.fullName)}
          </span>
          <div>
            <strong>{r.fullName}</strong>
            <small>MSSV: {r.studentCode}</small>
          </div>
        </div>
        <hr />
        {s ? (
          <>
            <h3>Phiên bản bài nộp</h3>
            <Dropdown
              label="Phiên bản bài nộp"
              options={Object.fromEntries(
                r.submissions.map((item, i) => [
                  String(i),
                  'Lần ' +
                    String(item.attemptNo).padStart(2, '0') +
                    (i === 0
                      ? ' · Mới nhất'
                      : ' · ' + dateParts(item.submittedAt).join(' · ')),
                ]),
              )}
              value={String(index)}
              onChange={(v) => {
                if (Number(v) !== index) move(Number(v));
              }}
            />
            <div className="version-time">
              {dateParts(s.submittedAt).join(' · ')}
              <StatusBadge tone={s.isLate ? 'amber' : 'green'}>
                {s.isLate ? 'Nộp trễ' : 'Đúng hạn'}
              </StatusBadge>
            </div>
            <Files key={s.submissionId} attempt={s} />
            <hr />
            <div className="grade-label">
              <label htmlFor="mark">Điểm số</label>
              {g && (
                <StatusBadge tone={published ? 'green' : 'amber'}>
                  {published ? 'Đã công bố' : 'Bản nháp'}
                </StatusBadge>
              )}
            </div>
            <div className="score-field">
              <input
                id="mark"
                disabled={busy}
                readOnly={published}
                inputMode="decimal"
                placeholder="0–10"
                value={value}
                aria-invalid={!!value && !valid}
                onChange={(e) => {
                  setValue(e.target.value);
                  show('');
                  fail('');
                }}
              />
              <span>/ 10</span>
            </div>
            {value && !valid && (
              <small role="alert">
                Nhập điểm từ 0 đến 10, tối đa hai chữ số thập phân.
              </small>
            )}
            <label htmlFor="feedback">Nhận xét</label>
            <textarea
              id="feedback"
              rows={4}
              disabled={busy}
              readOnly={published}
              placeholder="Nhập nhận xét cho sinh viên…"
              value={feedback}
              onChange={(e) => {
                setFeedback(e.target.value);
                show('');
                fail('');
              }}
            />
          </>
        ) : (
          <>
            <div className="no-work">
              <ClipboardList size={38} />
              <h3>Chưa nộp bài</h3>
              <p>Sinh viên chưa có bài nộp cho bài tập này.</p>
            </div>
            <div className="grade-note">
              <Clock3 size={16} /> Hạn nộp ·{' '}
              {dateParts(a.dueAt).reverse().join(', ')}
            </div>
          </>
        )}
        {service.preview && (
          <button
            disabled={busy}
            className="ask-revision"
            onClick={() => setModal('revision')}
          >
            <RotateCcw size={15} />
            Yêu cầu {s ? 'nộp lại' : 'nộp bài'}
          </button>
        )}
      </div>
      <footer>
        {service.preview && (
          <small>Bản mẫu · Chỉ lưu điểm trong phiên trình duyệt</small>
        )}
        <p role="status">{message}</p>
        {error && <p role="alert">{error}</p>}
        {s && !published && (
          <div className="grade-buttons">
            <button
              disabled={busy || !valid || !dirty}
              onClick={() => save(false)}
            >
              Lưu nháp
            </button>
            <button
              className="primary"
              disabled={busy || !valid}
              onClick={() => setModal('publish')}
            >
              {busy ? 'Đang lưu…' : 'Công bố điểm'}
            </button>
          </div>
        )}
      </footer>
      {modal && (
        <Modal
          title={
            modal === 'publish'
              ? 'Công bố điểm'
              : modal === 'discard'
                ? 'Bỏ thay đổi chưa lưu?'
                : s
                  ? 'Yêu cầu nộp lại'
                  : 'Yêu cầu nộp bài'
          }
          close={() => setModal(null)}
        >
          {modal === 'publish' ? (
            <>
              <p>Bạn có chắc muốn công bố điểm cho {r.fullName}?</p>
              <div className="grade-note">
                {title} · Lần {s.attemptNo}
                <strong>{formatScore(score)} / 10</strong>
              </div>
              <p>Sinh viên sẽ xem được điểm và nhận xét sau khi công bố.</p>
            </>
          ) : modal === 'discard' ? (
            <p>Điểm và nhận xét vừa nhập sẽ không được lưu.</p>
          ) : (
            <>
              <p>
                {r.fullName} · {r.studentCode}
              </p>
              <label>
                Hạn nộp mới
                <input
                  type="datetime-local"
                  value={revision}
                  onChange={(e) => setRevision(e.target.value)}
                />
              </label>
              <label>
                Lý do
                <textarea
                  rows={3}
                  value={reason}
                  onChange={(e) => setReason(e.target.value)}
                  placeholder="Nhập lý do yêu cầu…"
                />
              </label>
              <small>
                Hạn riêng cho sinh viên này. Bản mẫu không gửi thông báo.
              </small>
              {revision && new Date(revision).getTime() <= Date.now() && (
                <p role="alert">Chọn thời điểm trong tương lai.</p>
              )}
            </>
          )}
          <div className="grade-buttons">
            <button onClick={() => setModal(null)}>Hủy</button>
            {modal === 'publish' ? (
              <button className="primary" onClick={() => save(true)}>
                Công bố điểm
              </button>
            ) : modal === 'discard' ? (
              <button className="primary" onClick={() => move(next, true)}>
                Bỏ thay đổi
              </button>
            ) : (
              <button
                className="primary"
                disabled={
                  !reason.trim() ||
                  !revision ||
                  new Date(revision).getTime() <= Date.now()
                }
                onClick={() => {
                  setModal(null);
                  show(
                    'Đã mô phỏng yêu cầu đến ' +
                      revision.replace('T', ' ') +
                      '.',
                  );
                }}
              >
                Gửi yêu cầu
              </button>
            )}
          </div>
        </Modal>
      )}
    </dialog>
  );
}
