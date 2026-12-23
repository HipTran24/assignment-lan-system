import { useState } from 'react';
import { BookOpen, Plus, Merge, Pencil, ArrowDown } from 'lucide-react';
import Dropdown from '../../components/ui-kit/Dropdown';
import {
  Header,
  Grid,
  SearchBox,
  Actions,
  Modal,
  Footer,
  clean,
} from './Shared';
type Subject = { id: number; name: string; count: number };
export const subjects: Subject[] = [
  'Lập trình mạng máy tính',
  'Thực hành lập trình mạng máy tính',
  'Lập trình trên thiết bị di động',
  'Đồ án chuyên ngành Công nghệ thông tin',
  'Cơ sở dữ liệu nâng cao',
  'Quản lý dự án công nghệ thông tin',
  'Công nghệ phần mềm',
  'Lập trình Web',
  'Thực hành lập trình Web',
  'Phân tích thiết kế hệ thống',
  'Thực hành phân tích thiết kế hệ thống',
  'Thực hành phân tích thiết kế theo hướng đối tượng',
  'Đồ án cơ sở công nghệ thông tin',
  'Bảo mật thông tin',
  'Thực hành bảo mật thông tin',
  'Thực hành bảo mật thông tin nâng cao',
  'Thực hành phát triển phần mềm mã nguồn mở',
  'Trí tuệ nhân tạo',
  'Lập trình trên môi trường Windows',
  'Thực hành lập trình trên môi trường Windows',
  'Phân tích và quản trị cơ sở dữ liệu',
  'Thực hành quản trị cơ sở dữ liệu',
  'Kinh tế chính trị Mác - Lênin',
  'Chủ nghĩa xã hội khoa học',
  'Bóng chuyền 3',
].map((name, i) => ({ id: i + 1, name, count: i === 0 ? 1 : 0 }));
export function Subjects({
  rows,
  update,
}: {
  rows: Subject[];
  update: (r: Subject[]) => void;
}) {
  const [q, search] = useState(''),
    [edit, select] = useState<Subject>(),
    [mode, open] = useState(''),
    [error, fail] = useState('');
  const [source, from] = useState(''),
    [target, to] = useState('');
  const close = () => {
    select(undefined);
    open('');
    fail('');
    from('');
    to('');
  };
  const options = (except: string) =>
    Object.fromEntries(
      rows.filter((s) => String(s.id) !== except).map((s) => [s.id, s.name]),
    );
  const merging = mode === 'Gộp môn học';
  function save(form: HTMLFormElement) {
    if (merging) {
      const a = rows.find((s) => s.id === Number(source)),
        b = rows.find((s) => s.id === Number(target));
      if (!a || !b || a === b) return fail('Hãy chọn hai môn học khác nhau.');
      update(
        rows
          .filter((s) => s !== a)
          .map((s) => (s === b ? { ...b, count: a.count + b.count } : s)),
      );
    } else {
      const name = String(new FormData(form).get('name'))
        .trim()
        .replace(/\s+/g, ' ')
        .normalize();
      if (!name) return fail('Vui lòng nhập tên môn học.');
      if (
        rows.some(
          (s) =>
            s !== edit &&
            s.name.localeCompare(name, 'vi', { sensitivity: 'accent' }) === 0,
        )
      )
        return fail('Môn học đã tồn tại.');
      update(
        edit
          ? rows.map((s) => (s === edit ? { ...s, name } : s))
          : [
              { name, id: Math.max(...rows.map((s) => s.id)) + 1, count: 0 },
              ...rows,
            ],
      );
    }
    search('');
    close();
  }
  return (
    <>
      <Header
        title="Quản lý môn học"
        description="Quản lý danh mục môn học được sử dụng trong các lớp học."
      >
        <button className="ad-main" onClick={() => open('Thêm môn học')}>
          <Plus />
          Thêm môn học
        </button>
      </Header>
      <div className="ad-filters">
        <SearchBox value={q} change={search} placeholder="Tìm kiếm môn học…" />
        <button disabled={rows.length < 2} onClick={() => open('Gộp môn học')}>
          <Merge />
          Gộp môn học
        </button>
      </div>
      <Grid
        key={q + ':' + rows.length}
        rows={rows.filter((s) => clean(s.name).includes(clean(q)))}
        columns={['STT', 'Tên môn học', 'Số lớp', 'Thao tác']}
        unit="môn học"
        render={(s, i) => (
          <tr key={s.id}>
            <td>{String(i + 1).padStart(2, '0')}</td>
            <td>
              <div className="ad-id">
                <b>
                  <BookOpen />
                </b>
                <strong>{s.name}</strong>
              </div>
            </td>
            <td>{s.count}</td>
            <td>
              <Actions label={s.name}>
                <button
                  onClick={() => {
                    select(s);
                    open('Chỉnh sửa môn học');
                  }}
                >
                  <Pencil />
                  Chỉnh sửa
                </button>
                <button
                  disabled={rows.length < 2}
                  onClick={() => {
                    from(String(s.id));
                    open('Gộp môn học');
                  }}
                >
                  <Merge />
                  Gộp môn học
                </button>
              </Actions>
            </td>
          </tr>
        )}
      />
      {mode && (
        <Modal title={mode} close={close}>
          <form
            onSubmit={(e) => {
              e.preventDefault();
              save(e.currentTarget);
            }}
          >
            {merging ? (
              <>
                <div>
                  Môn học nguồn
                  <Dropdown
                    label="Chọn môn nguồn"
                    value={source}
                    options={options(target)}
                    onChange={from}
                  />
                </div>
                <ArrowDown className="mx-auto" />
                <div>
                  Môn học đích
                  <Dropdown
                    label="Chọn môn đích"
                    value={target}
                    options={options(source)}
                    onChange={to}
                  />
                </div>
                <p className="ad-note">
                  Các lớp thuộc môn nguồn sẽ được chuyển sang môn đích. Môn
                  nguồn sẽ bị xóa.
                </p>
              </>
            ) : (
              <label>
                Tên môn học *
                <input
                  name="name"
                  required
                  defaultValue={edit?.name}
                  placeholder="Nhập tên môn học"
                />
              </label>
            )}
            {error && <p role="alert">{error}</p>}
            <Footer
              close={close}
              submit={edit ? 'Lưu thay đổi' : mode}
              danger={merging}
            />
          </form>
        </Modal>
      )}
    </>
  );
}
