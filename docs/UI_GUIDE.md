# Giao diện LANClass

Trang mẫu sinh viên ở /assignments/101 với VITE_USE_MOCK=true. Dùng apps/frontend/src/styles/tokens.css làm nguồn màu và font chung. Không gọi CDN.

- Nền #F8FAFC, thẻ trắng, viền #E2E8F0. Chữ chính #0F172A, chữ phụ #475569. Navy #1E3A5F, hover #0F2942.
- Font hệ thống 14 px, tiêu đề trang 22–28 px, tiêu đề thẻ 18 px. Mã lớp, số lần nộp và SHA-256 dùng monospace.
- Khoảng cách theo bội số 4 px. Card .panel bo 14 px, đệm 16–24 px, cách nhau 20 px. Dưới 900 px chuyển một cột. Kiểm tra sinh viên từ 360 px và giảng viên từ 1024 px.
- DataTable dùng tiêu đề cột rõ nghĩa và chỉ cuộn ngang trong bảng. Dùng EmptyState nếu không có dữ liệu và LoadingSkeleton khi chờ.
- StatusBadge luôn có chữ. Xanh lá cho đúng hạn, vàng cho trễ, đỏ cho đóng, xanh navy cho thông tin. Chỉ hiện điểm PUBLISHED.
- Nút .primary dùng cho hành động chính. Nút biểu tượng cần aria-label. Giữ viền focus khi dùng bàn phím.
- AppShell nhận user theo vai trò. Khi tích hợp, thay mock bằng phiên đăng nhập, truyền MultiFileDropzone qua prop upload và thay đồng hồ máy bằng CountdownTimer đồng bộ server. Bản mẫu dùng tệp trong public/samples. Khi nối API, dùng downloadUrl và dung lượng do máy chủ trả về.

## Kiểm tra bản mẫu

Ở /assignments/101, đổi Vai trò mẫu để kiểm tra thanh điều hướng. Giảng viên chỉ xem thông tin lớp và đề. Quản trị viên không xem bài nộp. Bộ chọn này chỉ dùng khi chạy mock, không thay thế phân quyền máy chủ.

Dùng Tình huống để thử LAN, trạng thái tải, rỗng, lỗi, đã khóa và chưa nộp. Thử lại đưa giao diện về bình thường. Dùng Tab để đến liên kết bỏ qua điều hướng, Enter để chọn, phím mũi tên để cuộn bảng khi màn hình hẹp.
