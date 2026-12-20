# Assignment LAN System (`assignment-lan-system`)

**Hệ thống nộp bài tập trực tuyến qua mạng LAN** — Đồ án môn *Lập trình Mạng máy tính*.

- **Backend:** Java 25 LTS + Spring Boot 4.0.7 (`Virtual Threads`, `0.0.0.0:8080` TCP, `0.0.0.0:8081` UDP Discovery)
- **Database:** MySQL 8.0 local (`127.0.0.1:3306`, `utf8mb4_0900_as_ci`)
- **Frontend:** React 19 + TypeScript + Vite + Tailwind CSS v4 (offline 100%, không CDN/Google Fonts)
- **Đa nền tảng:** Chạy trực tiếp trên **Windows & macOS** (không cần Docker hay Nginx)

## Tài liệu dự án
- [PLAN.md](PLAN.md) — Đặc tả kỹ thuật, kiến trúc mạng LAN, giao thức HTTP/1.1 & UDP, 14 bảng CSDL 3NF.
- [TEAM_PLAN.md](TEAM_PLAN.md) — Kế hoạch phân công 2 giai đoạn (20/12 → 22/12/2026) cho 4 thành viên.
- [docs/API_CONTRACT.md](docs/API_CONTRACT.md) — Hợp đồng API JSON chung giúp Frontend & Backend chạy song song.
- [docs/UI_GUIDE.md](docs/UI_GUIDE.md) — Hướng dẫn design system (Tiên hoàn thiện ở `T1-4`).

## Phân nhánh Git cho 4 thành viên
| Thành viên | Nhánh GĐ 1 | Nhánh GĐ 2 | Vai trò |
| :--- | :--- | :--- | :--- |
| **Hiệp** | `feat/net-be-hiep` | `feat/core-lan-hiep` | Lead · Backend lõi · Hạ tầng mạng & Giao thức |
| **An** | `feat/db-an` | `feat/db-backup-an` | Database & Kết nối · Backup · BE nhẹ |
| **Tiên** | `feat/ui-design-tien` | `feat/ui-pages-tien` | FE Lead (Design System & Trang chính) · BE nhẹ |
| **Bảo** | `feat/ui-core-bao` | `feat/ui-admin-bao` | FE Logic/Auth/Admin · BE nhẹ |

## Chạy nhanh (Dev mode)

### 1. Frontend (Tiên & Bảo chạy độc lập bằng Mock Data)
```bash
cd apps/frontend
cp .env.example .env      # Mac/Linux (Windows: copy .env.example .env)
npm install
npm run dev               # Mở http://localhost:5173
```

### 2. Backend (Hiệp & An)
```bash
cd apps/backend
cp src/main/resources/application-local.yml.example src/main/resources/application-local.yml
mvn spring-boot:run -Dspring-boot.run.profiles=local
```

### 3. Build & chạy production 1 lệnh (Local LAN)
- **macOS:** `./scripts/build.sh && ./scripts/start.sh`
- **Windows:** `.\scripts\build.ps1; .\scripts\start.ps1`

### 4. Kiểm chứng mạng bằng `NetworkProbeCli`
```bash
javac tools/net-probe/NetworkProbeCli.java
java -cp tools/net-probe NetworkProbeCli 192.168.1.10 8080 8081
```
