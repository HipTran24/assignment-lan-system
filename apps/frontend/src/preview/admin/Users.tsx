import { useState } from 'react';
import {
  Users,
  GraduationCap,
  BookOpen,
  Lock,
  Plus,
  Eye,
  KeyRound,
  Unlock,
} from 'lucide-react';
import Dropdown from '../../components/ui-kit/Dropdown';
import { StatusBadge } from '../../components/ui-kit';
import {
  Header,
  Grid,
  SearchBox,
  Actions,
  Modal,
  Footer,
  clean,
} from './Shared';

const roles = {
  ADMIN: 'Quản trị viên',
  TEACHER: 'Giảng viên',
  STUDENT: 'Sinh viên',
};
type User = {
  name: string;
  username: string;
  email: string;
  code: string;
  role: keyof typeof roles;
  locked: boolean;
};
const names = [
  'Nguyễn Minh Quang',
  'Trần Thanh Hiệp',
  'Kiều Tiên',
  'Phạm Minh An',
  'Lê Hoàng Bảo',
  'Võ Ngọc Mai',
  'Bùi Quang Huy',
  'Hồ Gia Linh',
  'Trần Thu Hà',
  'Phan Hải Đăng',
];
export const accounts: User[] = Array.from({ length: 45 }, (_, i) => {
  const teacher = i % 11 === 0 && i < 44;
  const name =
    i === 44
      ? 'Quản trị hệ thống'
      : i < 10
        ? names[i]
        : ['Nguyễn', 'Trần', 'Phạm', 'Lê'][Math.floor(i / 10) - 1] +
          ' ' +
          names[i % 10].split(' ').slice(-2).join(' ');
  const username =
    i === 44
      ? 'admin'
      : teacher
        ? 'gv.' + clean(name.split(' ')[0]) + (i || '')
        : String(220000 + i);
  return {
    name,
    username,
    email: username + '@example.edu.vn',
    code: teacher || i === 44 ? '' : username,
    role: i === 44 ? 'ADMIN' : teacher ? 'TEACHER' : 'STUDENT',
    locked: i === 2 || i === 24,
  };
});
type Mode =
  | 'Tạo tài khoản'
  | 'Thông tin tài khoản'
  | 'Đặt lại mật khẩu'
  | 'Khóa tài khoản'
  | 'Mở khóa tài khoản';
export function UsersPage({
  rows,
  update,
}: {
  rows: User[];
  update: (r: User[]) => void;
}) {
  const [q, search] = useState(''),
    [role, filter] = useState(''),
    [status, setStatus] = useState('');
  const [dialog, open] = useState<{ mode: Mode; user?: User }>();
  const [kind, setKind] = useState('STUDENT'),
    [error, fail] = useState(''),
    [password, show] = useState('');
  const close = () => {
    open(undefined);
    fail('');
    show('');
    setKind('STUDENT');
  };
  const found = rows.filter(
    (u) =>
      (!role || role === u.role) &&
      (!status || u.locked === (status === 'locked')) &&
      clean([u.name, u.code, u.email, u.username].join(' ')).includes(clean(q)),
  );
  const stats = [
    ['Tổng tài khoản', rows.length, Users],
    ['Giảng viên', rows.filter((u) => u.role === 'TEACHER').length, BookOpen],
    [
      'Sinh viên',
      rows.filter((u) => u.role === 'STUDENT').length,
      GraduationCap,
    ],
    ['Đã khóa', rows.filter((u) => u.locked).length, Lock],
  ] as const;
  const user = dialog?.user,
    mode = dialog?.mode;
  const protectedAdmin = (u: User) =>
    u.role === 'ADMIN' &&
    !u.locked &&
    rows.filter((v) => v.role === 'ADMIN' && !v.locked).length === 1;
  function save(form: HTMLFormElement) {
    const data = new FormData(form),
      field = (s: string) => String(data.get(s) || '').trim();
    if (!user) {
      const name = field('name'),
        username = field('username'),
        email = field('email'),
        code = field('code');
      if (!name || !username || (kind === 'STUDENT' && !code))
        return fail('Vui lòng điền đủ các trường bắt buộc.');
      if (
        rows.some(
          (u) =>
            u.username.toLowerCase() === username.toLowerCase() ||
            (code && code === u.code),
        )
      )
        return fail('Tên đăng nhập hoặc mã sinh viên đã tồn tại.');
      update([
        {
          name,
          username,
          email,
          code,
          role: kind === 'STUDENT' ? 'STUDENT' : 'TEACHER',
          locked: false,
        },
        ...rows,
      ]);
      search('');
      filter('');
      setStatus('');
    } else if (mode !== 'Đặt lại mật khẩu') {
      if (protectedAdmin(user)) return;
      update(rows.map((u) => (u === user ? { ...u, locked: !u.locked } : u)));
      close();
      return;
    }
    show('Demo-' + crypto.getRandomValues(new Uint32Array(1))[0].toString(36));
  }
  return (
    <>
      <Header
        title="Quản lý tài khoản"
        description="Quản lý tài khoản giảng viên và sinh viên trong hệ thống."
      >
        <button
          className="ad-main"
          onClick={() => open({ mode: 'Tạo tài khoản' })}
        >
          <Plus />
          Tạo tài khoản
        </button>
      </Header>
      <div className="ad-stats">
        {stats.map(([label, n, Icon]) => (
          <section key={label} className="panel">
            <span>
              <Icon />
              {label}
            </span>
            <strong>{n}</strong>
          </section>
        ))}
      </div>
      <div className="ad-filters">
        <SearchBox
          placeholder="Tìm tên, mã hoặc email…"
          value={q}
          change={search}
        />
        <Dropdown
          label="Vai trò"
          value={role}
          options={{ '': 'Tất cả vai trò', ...roles }}
          onChange={filter}
        />
        <Dropdown
          label="Trạng thái"
          value={status}
          options={{
            '': 'Tất cả trạng thái',
            active: 'Hoạt động',
            locked: 'Đã khóa',
          }}
          onChange={setStatus}
        />
      </div>
      <Grid
        key={JSON.stringify([q, role, status, rows.length])}
        rows={found}
        columns={['Người dùng', 'Tên đăng nhập', 'Vai trò', 'Trạng thái', '']}
        unit="tài khoản"
        render={(u) => (
          <tr key={u.username}>
            <td>
              <div className="ad-id">
                <b>
                  {u.name
                    .split(/\s+/)
                    .slice(-2)
                    .map((w) => w[0])
                    .join('')
                    .toUpperCase()}
                </b>
                <div>
                  <strong>{u.name}</strong>
                  <small>{u.email}</small>
                </div>
              </div>
            </td>
            <td>{u.username}</td>
            <td>{roles[u.role]}</td>
            <td>
              <StatusBadge tone={u.locked ? 'red' : 'green'}>
                {u.locked ? 'Đã khóa' : 'Hoạt động'}
              </StatusBadge>
            </td>
            <td>
              <Actions label={u.name}>
                <button
                  onClick={() => open({ mode: 'Thông tin tài khoản', user: u })}
                >
                  <Eye />
                  Xem thông tin
                </button>
                <button
                  onClick={() => open({ mode: 'Đặt lại mật khẩu', user: u })}
                >
                  <KeyRound />
                  Đặt lại mật khẩu
                </button>
                <button
                  disabled={protectedAdmin(u)}
                  title={
                    protectedAdmin(u)
                      ? 'Không thể khóa quản trị viên cuối cùng'
                      : undefined
                  }
                  className={u.locked ? '' : 'ad-warn'}
                  onClick={() =>
                    open({
                      mode: u.locked ? 'Mở khóa tài khoản' : 'Khóa tài khoản',
                      user: u,
                    })
                  }
                >
                  {u.locked ? <Unlock /> : <Lock />}
                  {u.locked ? 'Mở khóa' : 'Khóa'} tài khoản
                </button>
              </Actions>
            </td>
          </tr>
        )}
      />
      {mode && (
        <Modal title={password ? 'Mật khẩu tạm' : mode} close={close}>
          {password ? (
            <>
              <p>Mật khẩu mẫu chỉ hiển thị một lần.</p>
              <code className="ad-note">{password}</code>
              <Footer close={close} />
            </>
          ) : user && mode === 'Thông tin tài khoản' ? (
            <>
              <dl>
                {Object.entries({
                  'Họ và tên': user.name,
                  'Vai trò': roles[user.role],
                  'Tên đăng nhập': user.username,
                  'Mã sinh viên': user.code || '—',
                  Email: user.email || '—',
                  'Trạng thái': user.locked ? 'Đã khóa' : 'Hoạt động',
                }).map(([k, v]) => (
                  <div key={k}>
                    <dt>{k}</dt>
                    <dd>{v}</dd>
                  </div>
                ))}
              </dl>
              <Footer close={close} />
            </>
          ) : (
            <form
              onSubmit={(e) => {
                e.preventDefault();
                save(e.currentTarget);
              }}
            >
              {user ? (
                <p>
                  Bạn muốn {mode.toLowerCase()} cho{' '}
                  <strong>
                    {user.name} ({user.username})
                  </strong>
                  ?
                </p>
              ) : (
                <>
                  <div>
                    Vai trò *
                    <Dropdown
                      label="Loại tài khoản"
                      value={kind}
                      onChange={setKind}
                      options={{ STUDENT: 'Sinh viên', TEACHER: 'Giảng viên' }}
                    />
                  </div>
                  <label>
                    Họ và tên *
                    <input required name="name" placeholder="Nhập họ và tên" />
                  </label>
                  {kind === 'STUDENT' && (
                    <label>
                      Mã sinh viên *
                      <input
                        required
                        name="code"
                        placeholder="Nhập mã sinh viên"
                      />
                    </label>
                  )}
                  <label>
                    Tên đăng nhập *
                    <input
                      required
                      name="username"
                      placeholder="Nhập tên đăng nhập"
                    />
                  </label>
                  <label>
                    Email
                    <input
                      name="email"
                      type="email"
                      placeholder="Nhập địa chỉ email"
                    />
                  </label>
                  <small className="ad-note">
                    Mật khẩu tạm sẽ được tạo tự động và chỉ hiển thị một lần.
                  </small>
                </>
              )}
              {error && <p role="alert">{error}</p>}
              <Footer
                close={close}
                submit={mode}
                danger={mode === 'Khóa tài khoản'}
              />
            </form>
          )}
        </Modal>
      )}
    </>
  );
}
