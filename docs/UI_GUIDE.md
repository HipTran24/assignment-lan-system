# LANClass · Quy ước giao diện

Mở `/assignments/101` với `VITE_USE_MOCK=true`. Nút **Công cụ kiểm thử** đổi vai trò và tình huống. Bản mẫu hoạt động offline, chỉ dùng font hệ thống và tài nguyên cục bộ.

## Màu sắc và bố cục

Dùng biến trong `apps/frontend/src/styles/tokens.css` hoặc các lớp Tailwind `bg-lan-surface`, `text-lan-primary`, `border-lan-border`, `rounded-lan-card`.

| Thành phần | Quy ước |
| --- | --- |
| Màu | Nền #F8FAFC, thẻ #FFFFFF, viền #E2E8F0, navy #1E3A5F, hover #0F2942 |
| Chữ | Tiêu đề 22–24 px, thẻ 16 px, nội dung 14 px, phụ 12–13 px. Dùng monospace cho SHA-256, AttemptNo và JoinCode |
| Khoảng cách | Dùng `--space-4` đến `--space-24` theo bước 4 px. Thẻ `.panel` bo 12 px, đệm 16–20 px, cách 16 px |
| Bố cục | Sidebar 220/72 px, topbar 56 px, nội dung 65/35. Từ 960 px trở xuống xếp một cột. Kiểm tra SV 360 px và GV 1024 px |
| Trạng thái | Luôn có chữ. Xanh lá cho đúng hạn, vàng cho trễ, đỏ cho đóng. Chỉ hiện điểm PUBLISHED |
| Tương tác | Nút chính cao 40 px. Giữ focus bàn phím. Nút chỉ có icon cần tên truy cập. Giữ nguyên chữ hiển thị trong tên truy cập của liên kết |

## Ví dụ dùng UI Kit

Ví dụ đặt trong `src/features/assignments/`, bên trong `AppShell`. Dropdown nhận giá trị chuỗi và trả khóa đã chọn qua `onChange`. DataTable tự cuộn ngang trong vùng bảng.

```tsx
import { useState } from 'react';
import Dropdown from '../../components/ui-kit/Dropdown';
import { DataTable, StatCard, StatusBadge } from '../../components/ui-kit';

export function Example() {
  const [filter, setFilter] = useState('all');
  return (
    <StatCard title="Lịch sử nộp">
      <Dropdown label="Lọc trạng thái" value={filter} onChange={setFilter}
        options={{ all: 'Tất cả', onTime: 'Đúng hạn' }} />
      <DataTable columns={['Lần nộp', 'Trạng thái']}>
        <tr><td><code>#1</code></td><td><StatusBadge tone="green">Đúng hạn</StatusBadge></td></tr>
      </DataTable>
      <button type="button" className="primary" onClick={() => setFilter('all')}>Đặt lại</button>
    </StatCard>
  );
}
```

Dùng `<LoadingSkeleton />` khi chờ và `<EmptyState>Chưa có bài nộp.</EmptyState>` khi rỗng.

## Ghép với phần của Bảo

- `preview/PreviewApp.tsx` chứa router mẫu, gồm cả `/classes`. Khi tích hợp, dùng một router chính và thay điểm vào PreviewApp. Không lồng hai BrowserRouter. Bộ chọn vai trò chỉ phục vụ demo.
- `preview/PreviewAssignment.tsx` cấp dữ liệu, giờ máy và MockUpload. Khi ghép, truyền `assignment`, `course`, `student`, `items` theo thứ tự mới nhất trước, `late`, `closed` và `countdown` từ nguồn chính thức vào AssignmentDetail.
- `renderUpload(onDismiss)` trả về giao diện nộp bài. Lần đầu hiển thị trong thẻ, khi nộp lại dùng `onDismiss` để đóng modal. Tích hợp MultiFileDropzone và CountdownTimer tại lớp gọi. Giữ API và xác thực trong module của nhóm.
