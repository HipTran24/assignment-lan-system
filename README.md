# Assignment LAN System (`assignment-lan-system`)

**Hệ thống nộp bài tập trực tuyến qua mạng LAN** — Đồ án môn *Lập trình Mạng máy tính*.

- **Backend:** Java 25 LTS + Spring Boot 4.0.7 (`Virtual Threads`, `0.0.0.0:8080` TCP HTTP/1.1, `0.0.0.0:8081` UDP Broadcast Discovery)
- **Database:** MySQL 8.0+ local (`127.0.0.1:3306` cô lập khỏi mạng LAN, collation `utf8mb4_0900_as_ci`)
- **Frontend:** React 19 + TypeScript + Vite + Tailwind CSS v4 (offline 100%, 0 CDN / 0 Google Fonts)
- **Đa nền tảng:** Chạy trực tiếp trên **Windows** (`.ps1`, `mvnw.cmd`) & **macOS** (`.sh`, `mvnw`) — không cần Docker hay Nginx

---

## Tài liệu dự án
- [PLAN.md](PLAN.md) — Đặc tả kiến trúc mạng LAN, giao thức UDP/TCP & HTTP/1.1 (`Keep-Alive`, `ETag`/`304`, `Range`/`206`, `chunked` ZIP, đồng bộ giờ `RTT/2`), 14 bảng CSDL 3NF.
- [TEAM_PLAN.md](TEAM_PLAN.md) — Kế hoạch phân công 2 giai đoạn cho 4 thành viên.
- [docs/API_CONTRACT.md](docs/API_CONTRACT.md) — Hợp đồng API REST `/api/v1` và chuẩn lỗi RFC 7807 `ProblemDetail`.
- [docs/DATABASE_DESIGN.md](docs/DATABASE_DESIGN.md) — Sơ đồ ERD, chứng minh chuẩn 3NF, phân quyền tối thiểu `app_user` và `EXPLAIN` truy vấn nóng.
- [docs/UI_GUIDE.md](docs/UI_GUIDE.md) — Quy chuẩn giao diện học thuật `LANClass`.

## Phân công thành viên
| Thành viên | Nhánh GĐ 1 | Nhánh GĐ 2 | Vai trò |
| :--- | :--- | :--- | :--- |
| **Hiệp** | `feat/net-be-hiep` | `feat/core-lan-hiep` | Lead · Backend lõi · Hạ tầng mạng & Giao thức HTTP/1.1 / UDP |
| **An** | `feat/db-an` | `feat/db-backup-an` | Database 3NF & Kết nối · Backup/Restore · Subjects & Audit Logs |
| **Tiên** | `feat/ui-design-tien` | `feat/ui-pages-tien` | FE Lead (Design System, Chi tiết lớp/bài tập, Chấm điểm) · Members API |
| **Bảo** | `feat/ui-core-bao` | `feat/ui-admin-bao` | FE Logic/Auth/Admin (`RTT/2`, Dropzone, System/Logs) · Classes/System API |

---

## Hướng dẫn khởi chạy toàn hệ thống (Production LAN — Windows & macOS)

### Bước 1: Khởi tạo CSDL MySQL (`127.0.0.1:3306`) & đóng gói ứng dụng
```bash
# 1. Sao chép cấu hình mẫu (tùy chọn)
cp .env.example .env      # Windows PowerShell: Copy-Item .env.example .env

# 2. Tạo database assignment_lan (utf8mb4_0900_as_ci) và 2 tài khoản migration_admin / app_user
mysql -h 127.0.0.1 -P 3306 -u root -p < scripts/setup-db.sql

# 3. Đóng gói Frontend React vào trong Spring Boot fat JAR
./scripts/build.sh        # Windows PowerShell: .\scripts\build.ps1
```

### Bước 2: Chạy Flyway Migration (`V1` + `V2`) & áp phân quyền bảng cho `app_user`
```bash
# Chạy migration lần đầu bằng tài khoản migration_admin rồi áp quyền bảng cho app_user
DB_APP_USER=migration_admin DB_APP_PASSWORD=change_me_migration ./scripts/start.sh --migrate --spring.main.web-application-type=none --app.discovery.enabled=false
mysql -h 127.0.0.1 -P 3306 -u root -p < scripts/setup-db.sql
```
*(Trên Windows PowerShell: đặt `$env:DB_APP_USER="migration_admin"; $env:DB_APP_PASSWORD="change_me_migration"` rồi chạy `.\scripts\start.ps1 --migrate --spring.main.web-application-type=none --app.discovery.enabled=false`, sau đó xóa 2 biến tạm `Remove-Item Env:DB_APP_USER, Env:DB_APP_PASSWORD` và chạy lại `setup-db.sql`).*

### Bước 3: Khởi động máy chủ LAN (`0.0.0.0:8080` TCP & `0.0.0.0:8081` UDP)
- **macOS:** `./scripts/start.sh`
- **Windows:** `.\scripts\start.ps1`

Truy cập trình duyệt tại `http://localhost:8080` (hoặc `http://<IP-LAN-Máy-Chủ>:8080` từ các máy trạm cùng mạng LAN).

### Tài khoản Demo (tạo sẵn bởi `V2__seed_demo.sql`)
| Vai trò | Tên đăng nhập | Mật khẩu | Ghi chú |
| :--- | :--- | :--- | :--- |
| **Quản trị viên (`ADMIN`)** | `admin` | `Demo@123` | Giám sát máy chủ LAN, AuditLogs, môn học, lớp học |
| **Giảng viên (`TEACHER`)** | `gv.nguyen` | `Demo@123` | Phụ trách lớp `NET2026A` (42 sinh viên) |
| **Sinh viên (`STUDENT`)** | `<MSSV>` (42 SV thực tế, VD: `2380600636`) | `<MSSV>` tương ứng | Xem hạn đếm ngược `RTT/2`, nộp tệp `SHA-256`, xem điểm |

---

## Kiểm định Giao thức Mạng & Sao lưu / Phục hồi

### 1. Kiểm chứng mạng LAN bằng `NetworkProbeCli` (thuần Java 25, không cần Wireshark)
```bash
javac tools/net-probe/NetworkProbeCli.java
java -cp tools/net-probe NetworkProbeCli 127.0.0.1 8080 8081 --auto-auth --strict
```
Kiểm định tự động: UDP Broadcast Discovery (`:8081`), TCP `:8080` mở / MySQL `:3306` cô lập khỏi LAN, đồng bộ giờ SNTP `RTT/2`, hiệu năng HTTP/1.1 `Keep-Alive`, `ETag` (`304`), `Range` (`206`), và `Transfer-Encoding: chunked` ZIP.

### 2. Sao lưu & Khôi phục dữ liệu (`TC15`)
- **macOS:** `./scripts/backup.sh` và `./scripts/restore.sh --force`
- **Windows:** `.\scripts\backup.ps1` và `.\scripts\restore.ps1 -Force`

### 3. Chạy Frontend độc lập ở chế độ Mock (Dev mode)
```bash
cd apps/frontend
npm install
VITE_USE_MOCK=true npm run dev   # Mở http://localhost:5173
```
