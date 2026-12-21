import { useEffect, useState } from 'react';
import {
  ChevronRight,
  RefreshCw,
  Clock3,
  HardDrive,
  Network,
  Server,
  Radio,
} from 'lucide-react';
import { StatusBadge } from '../../components/ui-kit';
import Dropdown from '../../components/ui-kit/Dropdown';
import { Header, Grid, Modal, Footer } from './Shared';
const events = [
  [
    'SUBMIT',
    'Nộp bài',
    'SUBMISSION',
    'Bài nộp',
    'Lần nộp thứ 2, gồm 2 tệp.',
    'blue',
  ],
  ['GRADE', 'Chấm điểm', 'SUBMISSION', 'Bài nộp', 'Lưu điểm nháp.', 'green'],
  ['LOGIN', 'Đăng nhập', 'USER', 'Tài khoản', 'Đăng nhập thành công.', 'blue'],
  [
    'JOIN_CLASS',
    'Tham gia lớp',
    'CLASS',
    'Lớp học',
    'Tham gia lớp bằng mã lớp.',
    'green',
  ],
  [
    'LOCK',
    'Khóa bài tập',
    'ASSIGNMENT',
    'Bài tập',
    'Giảng viên đã khóa bài tập.',
    'amber',
  ],
] as const;
const logs = Array.from({ length: 128 }, (_, i) => {
  const [action, label, type, object, description, tone] =
    events[i % events.length];
  const at = new Date(Date.UTC(2026, 11, 22, 9, 32 - i * 75, 15)).toISOString();
  const actor = [3, 2, 4, 8, 2][i % 5];
  return {
    id: 128 - i,
    action,
    label,
    type,
    object,
    description,
    tone,
    day: at.slice(0, 10),
    date: at.slice(0, 10).split('-').reverse().join('/'),
    time: at.slice(11, 19),
    actor: 'ID #' + String(actor).padStart(2, '0'),
    target: type === 'USER' ? actor : 1002 - i,
    ip: '192.168.1.' + [42, 10, 25, 19, 10][i % 5],
  };
});
function Refresh({ done }: { done?: () => void }) {
  const [busy, set] = useState(false);
  useEffect(() => {
    if (!busy) return;
    const timer = setTimeout(() => {
      set(false);
      done?.();
    }, 450);
    return () => clearTimeout(timer);
  }, [busy, done]);
  return (
    <button disabled={busy} onClick={() => set(true)}>
      <RefreshCw className={busy ? 'animate-spin' : ''} />
      {busy ? 'Đang tải…' : 'Làm mới'}
    </button>
  );
}
export function Logs() {
  const [from, start] = useState(''),
    [to, end] = useState(''),
    [action, filter] = useState(''),
    [log, select] = useState<(typeof logs)[number]>();
  const rows = logs.filter(
    (l) =>
      (!from || l.day >= from) &&
      (!to || l.day <= to) &&
      (!action || action === l.action),
  );
  return (
    <>
      <Header
        title="Nhật ký hệ thống"
        description="Theo dõi lịch sử hoạt động của người dùng trong hệ thống."
      >
        <Refresh />
      </Header>
      <div className="ad-filters">
        <label>
          Từ ngày
          <input
            type="date"
            max={to}
            value={from}
            onChange={(e) => start(e.target.value)}
          />
        </label>
        <label>
          Đến ngày
          <input
            type="date"
            min={from}
            value={to}
            onChange={(e) => end(e.target.value)}
          />
        </label>
        <Dropdown
          label="Hành động"
          value={action}
          onChange={filter}
          options={{
            '': 'Tất cả hành động',
            ...Object.fromEntries(events.map((e) => [e[0], e[1]])),
          }}
        />
        <button
          onClick={() => {
            start('');
            end('');
            filter('');
          }}
        >
          Xóa lọc
        </button>
      </div>
      {to && from > to ? (
        <p role="alert">Ngày bắt đầu phải trước hoặc trùng ngày kết thúc.</p>
      ) : (
        <Grid
          key={from + to + action}
          size={20}
          unit="hoạt động"
          rows={rows}
          columns={[
            'Thời gian',
            'Người dùng',
            'Hành động',
            'Đối tượng',
            'Địa chỉ IP',
            '',
          ]}
          render={(l) => (
            <tr key={l.id} onClick={() => select(l)}>
              <td>
                {l.date}
                <small>{l.time}</small>
              </td>
              <td>{l.actor}</td>
              <td>
                <StatusBadge tone={l.tone}>{l.label}</StatusBadge>
              </td>
              <td>
                {l.object}
                <small>#{l.target}</small>
              </td>
              <td>
                <code>{l.ip}</code>
              </td>
              <td>
                <button aria-label={'Xem nhật ký ' + l.id}>
                  <ChevronRight />
                </button>
              </td>
            </tr>
          )}
        />
      )}
      {log && (
        <Modal title="Chi tiết nhật ký" drawer close={() => select(undefined)}>
          <StatusBadge tone={log.tone}>{log.label}</StatusBadge>
          <p>
            {log.date} · {log.time}
          </p>
          <h3>Thông tin hoạt động</h3>
          <dl>
            {Object.entries({
              'Mã nhật ký': '#' + log.id,
              'Người thực hiện': log.actor,
              'Hành động': log.action,
              'Đối tượng': log.type,
              'Mã đối tượng': '#' + log.target,
              'Địa chỉ IP': log.ip,
            }).map(([k, v]) => (
              <div key={k}>
                <dt>{k}</dt>
                <dd>{v}</dd>
              </div>
            ))}
          </dl>
          <h3>Nội dung chi tiết</h3>
          <p>{log.description}</p>
          <Footer close={() => select(undefined)} />
        </Modal>
      )}
    </>
  );
}
export function System() {
  const [time, setTime] = useState(() => new Date());
  const date = time.toLocaleDateString('vi-VN'),
    clock = time.toLocaleTimeString('vi-VN');
  const cards = [
    ['Địa chỉ IP LAN', '192.168.1.10', 'Máy chủ nội bộ', Network],
    ['Thời gian hoạt động', '01 giờ 12 phút', 'Uptime', Clock3],
    ['Dung lượng trống', '80 GiB', 'data/storage', HardDrive],
  ] as const;
  return (
    <>
      <Header
        title="Trạng thái hệ thống"
        description={'Cập nhật lần cuối lúc ' + clock + ' · ' + date}
      >
        <Refresh done={() => setTime(new Date())} />
      </Header>
      <div className="ad-stats">
        {cards.map(([label, value, note, Icon]) => (
          <section className="panel" key={label}>
            <span>
              <Icon />
              {label}
            </span>
            <strong>{value}</strong>
            <small>{note}</small>
          </section>
        ))}
      </div>
      <div className="ad-network">
        <section className="panel">
          <h2>
            <Radio />
            Cấu hình mạng
          </h2>
          <dl>
            <div>
              <dt>HTTP Server</dt>
              <dd>TCP 8080</dd>
            </div>
            <div>
              <dt>UDP Discovery</dt>
              <dd>UDP 8081</dd>
            </div>
            <div>
              <dt>MySQL</dt>
              <dd>TCP 3306</dd>
            </div>
            <div>
              <dt>Truy cập LAN vào MySQL</dt>
              <dd>
                <StatusBadge>Đã giới hạn</StatusBadge>
              </dd>
            </div>
          </dl>
        </section>
        <section className="panel">
          <h2>
            <Server />
            Thông tin máy chủ
          </h2>
          <p>Giờ máy chủ</p>
          <strong>{clock}</strong>
          <small>{date}</small>
          <hr />
          <p>Sao lưu gần nhất</p>
          <b>Chưa có dữ liệu</b>
        </section>
      </div>
    </>
  );
}
