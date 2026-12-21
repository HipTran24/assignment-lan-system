import { useEffect, useState, type ReactNode } from 'react';
import {
  CalendarClock,
  ChevronRight,
  FileText,
  Download,
  CheckCircle2,
  Clock3,
} from 'lucide-react';
import {
  mockSubmissions,
  mockClasses,
  type AssignmentDetailDto,
} from '../../mocks';
import {
  StatusBadge,
  StatCard,
  DataTable,
  EmptyState,
} from '../../components/ui-kit';
import MockUpload from './MockUpload';

const date = (value: string) =>
  new Date(value).toLocaleString('vi-VN', {
    dateStyle: 'short',
    timeStyle: 'short',
    timeZone: 'Asia/Ho_Chi_Minh',
  });
const size = (n: number) =>
  n >= 1048576
    ? (n / 1048576).toFixed(2) + ' MiB'
    : Math.ceil(n / 1024) + ' KiB';

export default function AssignmentDetail({
  assignment: a,
  upload,
  student,
  submitted,
}: {
  assignment: AssignmentDetailDto;
  upload?: ReactNode;
  student: boolean;
  submitted: boolean;
}) {
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    const id = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(id);
  }, []);
  const late = now > Date.parse(a.dueAt);
  const closed =
    a.isLocked ||
    a.status !== 'PUBLISHED' ||
    now > Date.parse(a.lateUntil ?? a.dueAt);
  const seconds = Math.max(
    0,
    Math.floor(
      (Date.parse(late && a.lateUntil ? a.lateUntil : a.dueAt) - now) / 1000,
    ),
  );
  const history = student && submitted ? mockSubmissions : [];
  const latest = history[0];
  const grade = latest?.grade;
  return (
    <article id="assignment">
      <div id="course" className="crumb">
        <span>{a.className}</span>
        <ChevronRight size={15} />
        Bài tập
      </div>
      <h1>{a.title}</h1>
      <div className="deadline">
        <CalendarClock size={17} /> Hạn nộp {date(a.dueAt)}
        <StatusBadge tone={closed ? 'red' : late ? 'amber' : 'green'}>
          {a.isLocked
            ? 'Đã khóa'
            : closed
              ? 'Đã đóng'
              : late
                ? 'Nhận bài trễ'
                : 'Còn hạn'}
        </StatusBadge>
      </div>
      <div className="columns">
        <div className="stack">
          <section className="panel">
            <h2>Yêu cầu bài tập</h2>
            <p>{a.description}</p>
            <h3 id="resources">Tệp mẫu ({a.files.length})</h3>
            {a.files.map((f) => (
              <div className="file" key={f.fileId}>
                <FileText size={20} />
                <div className="min-w-0 break-all">
                  <strong>{f.originalName}</strong>
                  <small className="block">{size(f.sizeBytes)}</small>
                </div>
                <a
                  className="download"
                  href={f.downloadUrl}
                  download={f.originalName}
                  aria-label={'Tải tệp mẫu ' + f.originalName}
                >
                  <Download size={18} />
                </a>
              </div>
            ))}
          </section>
          {student &&
            (upload ?? (
              <MockUpload extensions={a.allowedExtensions} closed={closed} />
            ))}
        </div>
        <div className="stack">
          {student ? (
            <>
              <StatCard title="Trạng thái nộp">
                <div className="flex gap-2 items-center font-semibold text-green-800">
                  {latest && <CheckCircle2 size={19} />}
                  {latest ? 'Đã nộp lần ' + latest.attemptNo : 'Chưa nộp'}
                </div>
                {latest && <p className="mt-1">{date(latest.submittedAt)}</p>}
                {!closed && (
                  <div className="timer">
                    <span className="flex items-center gap-2">
                      <Clock3 size={16} />
                      {late ? 'Thời gian nộp trễ còn lại' : 'Thời gian còn lại'}
                    </span>
                    <strong>
                      {Math.floor(seconds / 86400)} ngày{' '}
                      {Math.floor(seconds / 3600) % 24} giờ{' '}
                      {Math.floor(seconds / 60) % 60} phút
                    </strong>
                  </div>
                )}
              </StatCard>
              {grade?.status === 'PUBLISHED' && (
                <StatCard title="Điểm số">
                  <StatusBadge tone="blue">Đã công bố</StatusBadge>
                  <div className="score">
                    <b>{grade.score.toLocaleString('vi-VN')}</b> / 10
                  </div>
                  <strong>Nhận xét của giảng viên</strong>
                  <p>{grade.feedback}</p>
                </StatCard>
              )}
            </>
          ) : (
            <StatCard title="Thông tin lớp">
              <StatusBadge tone="blue">Đã công bố</StatusBadge>
              <h3>{mockClasses[0].teacherName}</h3>
              <p>{mockClasses[0].memberCount} sinh viên</p>
              <h3>Định dạng được phép</h3>
              <p>{a.allowedExtensions.join(', ').toUpperCase()}</p>
              {a.lateUntil && (
                <>
                  <h3>Hạn nhận bài trễ</h3>
                  <p>{date(a.lateUntil)}</p>
                </>
              )}
            </StatCard>
          )}
        </div>
      </div>
      {student && (
        <section id="history" className="panel">
          <h2>Lịch sử nộp bài</h2>
          {history.length ? (
            <DataTable
              columns={[
                'Lần nộp',
                'Thời gian',
                'Dung lượng',
                'SHA-256',
                'Trạng thái',
              ]}
            >
              {history.map((s) => (
                <tr key={s.submissionId}>
                  <td>
                    <code>#{s.attemptNo}</code>
                  </td>
                  <td>{date(s.submittedAt)}</td>
                  <td>{size(s.files.reduce((n, f) => n + f.sizeBytes, 0))}</td>
                  <td>
                    {s.files.map((f) => (
                      <code
                        className="block"
                        key={f.fileId}
                        title={f.originalName + ' · ' + f.sha256}
                      >
                        {f.sha256.slice(0, 10)}…
                      </code>
                    ))}
                  </td>
                  <td>
                    <StatusBadge tone={s.isLate ? 'amber' : 'green'}>
                      {s.isLate ? 'Nộp trễ' : 'Đúng hạn'}
                    </StatusBadge>
                  </td>
                </tr>
              ))}
            </DataTable>
          ) : (
            <EmptyState>Chưa có lần nộp nào.</EmptyState>
          )}
        </section>
      )}
    </article>
  );
}
