# KẾ HOẠCH PHÂN CÔNG NHÓM (2 GIAI ĐOẠN: 20/12 → 22/12/2026)

> **Đề tài:** Hệ thống nộp bài tập trực tuyến qua mạng LAN (*Môn Lập trình Mạng máy tính*)  
> **Stack chốt:** **Java 25 LTS + Spring Boot 4.x** (`Virtual Threads`, `0.0.0.0:8080` TCP, `0.0.0.0:8081` UDP) · **MySQL 8.0** (`127.0.0.1:3306`, `utf8mb4_0900_as_ci`) · **React 19 + TypeScript + Vite + Tailwind CSS + shadcn/ui** (offline 100%, không Docker/Nginx) · **Windows & macOS**.  
> **Tài liệu kỹ thuật tham chiếu:** `PLAN.md` và file `.docx` kế hoạch tổng thể.

---

## 1. Mốc thời gian & Nguyên tắc "Không chờ đợi nhau"

- **Giai đoạn 1 (Nền móng & Bản mẫu độc lập):** Bắt đầu **20/12 (21:30)** → Hoàn thành trước **18:00 ngày 21/12/2026**.
- **Giai đoạn 2 (Hoàn thiện, Ghép nối & Kiểm thử LAN):** **18:00 ngày 21/12** → Hoàn thành trước **20:00 ngày 22/12/2026** *(Đóng băng tính năng — Feature Freeze lúc **14:00 ngày 22/12**)*.

### 3 quy tắc giúp 4 người chạy song song 100%
1. **Hiệp mở đường bằng Contract (tối 20/12, ~2 giờ):** Dựng sẵn monorepo, `docs/API_CONTRACT.md` (mẫu JSON request/response), `apps/frontend/src/mocks/` (dữ liệu giả khớp contract) và cấu hình `main` branch. Xong bước này **cả 3 người còn lại chạy độc lập ngay**.
2. **Tách nhánh Git & thư mục không chồng lấn:** Mỗi người làm trên branch riêng (`feat/db-*`, `feat/ui-design-*`, `feat/ui-core-*`, `feat/net-be-*`), không sửa cùng một file cùng lúc.
3. **Frontend chạy trước bằng Mock Data:** Tiên và Bảo không chờ Backend/DB của An & Hiệp; đến chiều 21/12 chỉ cần đổi cờ `VITE_USE_MOCK=false` là nối sang API thật.

---

## 2. Tinh gọn phạm vi MVP (Đúng trọng tâm tên đề tài trong 48 giờ)

| Bắt buộc xong trước 20:00 ngày 22/12 (MVP) | Dời sang mở rộng (làm khi dư giờ) |
| :--- | :--- |
| **Hạ tầng LAN & Lập trình mạng:** `0.0.0.0:8080` TCP, **`UdpDiscoveryResponder` (`:8081`)**, **`NetworkProbeCli`**, HTTP/1.1 (`Keep-Alive`, `gzip` chọn lọc, **`ETag`/`304`**, **`Range`/`206`**, **`chunked` ZIP**), đồng bộ giờ **`RTT/2`**, khóa chặt `MySQL 3306` chỉ `127.0.0.1` | `Notifications` & `NotificationRecipients` (chuông thông báo) |
| **Xác thực gọn:** `HttpSession` + BCrypt (cost 10) + CSRF + khóa 5 lần sai + 3 vai trò (`ADMIN`, `TEACHER`, `STUDENT`), **seed sẵn tài khoản demo** | `RevisionRequests` (yêu cầu nộp lại riêng) |
| **Lớp học & Bài tập:** Tạo lớp (`JoinCode`), SV tham gia lớp, loại SV (`REMOVED`), tạo bài + tệp đề + công bố + khóa/mở khóa (`PATCH .../lock`) | UI gộp môn (`Subjects merge`) & bắt buộc đổi mật khẩu lần đầu |
| **Nộp bài (Trọng tâm đề tài):** 1–5 tệp (≤ 50 MiB), stream `64 KiB` + **SHA-256 1 lượt** + Tika `Metadata` + **`ClientRequestId` chống trùng** + `SELECT ... FOR UPDATE` + **`ATOMIC_MOVE`** + lịch sử `AttemptNo` | Import CSV danh sách SV |
| **Chấm điểm & Xuất bài:** `DRAFT` → `PUBLISHED`, xuất **CSV (UTF-8 BOM, chống injection)** và tải **ZIP theo luồng (`chunked`, `BEST_SPEED`)** | HTTPS/TLS nội bộ & HTTP/2 |
| **Giám sát & An toàn:** `AuditLogs` (chỉ `ADMIN` xem, thu hồi `UPDATE/DELETE` của `app_user`), trang `/admin/system` (IP LAN, cổng, đĩa trống), `backup`/`restore` | — |

> **CSDL MVP gọn:** **11 bảng lõi chuẩn 3NF** (`Users`, `Subjects`, `Classes`, `ClassMembers`, `Assignments`, `AssignmentAllowedExtensions`, `AssignmentFiles`, `Submissions`, `SubmissionFiles`, `Grades`, `AuditLogs`). *(An có thể tạo sẵn thêm 3 bảng mở rộng `RevisionRequests`, `Notifications`, `NotificationRecipients` ở cuối `V1__init.sql` nếu muốn giữ nguyên ERD 14 bảng — không ảnh hưởng tiến độ Backend/Frontend MVP.)*

---

## 3. Phân vai & Ranh giới thư mục sở hữu

| Thành viên | Vai trò chính | Thư mục sở hữu chính (tránh đụng file) |
| :--- | :--- | :--- |
| **Hiệp** | Lead · Backend lõi · Hạ tầng mạng & Giao thức | `common/` (Storage, Tika, UDP `8081`), `auth/`, `assignment/`, `submission/`, `grading/`, `tools/net-probe/`, `scripts/build.*`, `scripts/start.*` |
| **An** | Database & Kết nối · Backup · Backend nhẹ | `scripts/setup-db.sql`, `db/migration/`, `scripts/backup.*`, `scripts/restore.*`, Entity/Repository, `audit/` (API đọc log), `subject/` (`GET`) |
| **Tiên** | Frontend Lead (Design System & Trang chính) · Backend nhẹ | `src/styles/`, `src/layouts/`, `src/components/ui-kit/`, trang `/assignments/:id`, `/classes/:classId`, `/assignments/:id/submissions`, `docs/UI_GUIDE.md` |
| **Bảo** | Frontend (Logic dùng chung, Auth, Admin) · Backend nhẹ | `src/api/`, `src/stores/`, `src/mocks/`, `src/components/logic/`, trang `/login`, `/classes`, `/admin/*`, API `GET /time`, `GET /admin/system`, `POST /classes/join` |

---

## 4. GIAI ĐOẠN 1 — Hoàn thành trước 18:00 ngày 21/12/2026

> **Mục tiêu GĐ 1:** Dựng xong codebase + DB ánh xạ & seed chạy sạch + **1 trang chính mẫu chuẩn học thuật** (làm chuẩn cho toàn bộ UI) + bộ component logic & khung mạng UDP/CLI chạy được.

### Lộ trình tuần tự thông minh
```text
20/12  21:30 ──► 23:30  [Hiệp] Dựng codebase, API_CONTRACT.md, Mock JSON, push main
                                   │
                    ┌──────────────┼──────────────┬──────────────┐ (song song độc lập)
                    ▼              ▼              ▼              ▼
21/12  08:00 ──► 15:00          [An]           [Tiên]          [Bảo]          [Hiệp]
                             DB 3NF + seed   Trang mẫu       Auth/Dropzone   UDP :8081 + CLI
                             + Entity/Repo   /assignments/id + Timer + API   + Auth + Storage
                                   │              │              │              │
21/12  16:00 ──► 18:00  ───────────┴──────► [CẢ NHÓM] Merge vào main & Smoke Check GĐ 1
```

### Task chi tiết từng thành viên (GĐ 1)

#### Hiệp — Khởi tạo & Nền tảng mạng (nhánh `feat/net-be-hiep`)
- **[20/12, 21:30–23:30 — Ưu tiên số 1, mở khóa cả nhóm]:**
  - Khởi tạo repo Git & monorepo: `apps/backend` (**Java 25 LTS + Spring Boot 4.x**, Maven Wrapper `mvnw`/`mvnw.cmd`), `apps/frontend` (**React 19 + Vite + TypeScript + Tailwind + shadcn/ui**, **font cục bộ/hệ thống, 0 CDN**), `tools/net-probe`, `scripts/`, `docs/`.
  - Viết `docs/API_CONTRACT.md` chốt JSON cho 12 endpoint MVP + tạo `apps/frontend/src/mocks/` khớp 100% contract (có biến `VITE_USE_MOCK`).
  - Push khung lên `main` và báo nhóm `git pull`.
- **[21/12, 08:00–16:00 — Song song độc lập]:**
  - Cài **`common/`**: `StorageService` (`java.nio.file.Path`, `data/tmp` → `ATOMIC_MOVE` → `data/storage`), `DigestOutputStream` (SHA-256 1 lượt), Tika kèm `Metadata`, exception handler RFC 7807 `ProblemDetail`.
  - Cài **`auth/`**: `HttpSession`, BCrypt (cost 10), CSRF (`X-XSRF-TOKEN`), khóa tạm 5 phút sau 5 lần sai (`POST /auth/login`, `/logout`, `GET /auth/me`).
  - Cài **`UdpDiscoveryResponder` (`UDP 8081`, `DatagramSocket`)** + khung **`tools/net-probe` (`NetworkProbeCli`)** test được UDP discovery & TCP connect `8080`/`3306`.
  - Viết `scripts/build.ps1`/`.sh` & `start.ps1`/`.sh` bản đầu.
- **Done khi:** Chạy được JAR cổng `8080`, `UdpDiscoveryResponder` trả lời gói `UDP 8081`, `NetworkProbeCli` chạy thành công từ máy khác.

#### An — Ánh xạ Database & Kết nối (nhánh `feat/db-an`, *bàn giao PR trước 14:00 21/12*)
- Viết **`scripts/setup-db.sql`**: tạo DB collation **`utf8mb4_0900_as_ci`**, tạo 2 user **`migration_admin`** (Flyway + `mysqldump`) và **`app_user`** (chỉ `SELECT/INSERT` trên `AuditLogs`, **thu hồi `UPDATE/DELETE`**).
- Viết **`V1__init.sql`**: ánh xạ đầy đủ **11 bảng lõi** (có thể thêm 3 bảng mở rộng ở cuối file) kèm `PK`, `FK`, `UK`, `CHECK` (`Role`, `StudentCode`, `LateUntil > DueAt`, `Score 0..10`, `SizeBytes > 0`), và toàn bộ **chỉ mục nóng**.
- Viết **`V2__seed_demo.sql`**: nạp sẵn 1 `ADMIN`, 1 `TEACHER`, 40 `STUDENT` (mật khẩu hash BCrypt cost 10 rõ ràng để test), 2 môn học (gồm kiểm chứng `"Toán"` vs `"Toan"`), 1 lớp có `JoinCode`, 2 bài tập mẫu (1 bài `PUBLISHED`).
- Cấu hình **`application.yml` / `application-local.yml`**: kết nối MySQL `127.0.0.1:3306`, **HikariCP pool `20`**, **`spring.jpa.open-in-view: false`**, Flyway chạy tự động.
- Tạo các **JPA Entity + Spring Data Repository** khớp 100% schema SQL (dùng kiểu thời gian `Instant` / UTC).
- Viết 1 bài test chứng minh: (1) Flyway migrate sạch trên MySQL 8.0 thật, (2) `"Toán"` ≠ `"Toan"`, (3) `app_user` bị từ chối `DELETE` trên `AuditLogs`.
- **Done khi:** `V1` + `V2` chạy sạch không lỗi trên máy An và PR merged về `main` trước 16:00.

#### Tiên — Design System & Trang chính mẫu (nhánh `feat/ui-design-tien`, *bàn giao PR trước 15:00 21/12*)
- **Định hướng thẩm mỹ:** **Clean, chuyên nghiệp, chuẩn học thuật** (giống hệ thống LMS đại học hiện đại — không lòe loẹt, mật độ thông tin rõ ràng, WCAG AA, responsive ≥ 360px cho SV & ≥ 1024px cho GV):
  - Bảng màu gợi ý: nền `#F8FAFC`, surface thẻ `#FFFFFF`, màu nhấn học thuật xanh navy `#1E3A5F` (hover `#0F2942`), viền `#E2E8F0`, trạng thái dịu kèm chữ rõ (`Đúng hạn`, `Nộp trễ`, `Đã khóa`, `Chưa nộp`, `Đã công bố`).
  - Typography: font hệ thống / local (không Google Fonts/CDN), phân cấp rõ tiêu đề, metadata mono (`SHA-256`, `JoinCode`, `AttemptNo`).
- Dựng **`AppShell`** (Sidebar trái theo vai trò + Topbar hiển thị tên/vai trò + badge trạng thái kết nối LAN), **`StatusBadge`**, **`StatCard`**, **`DataTable`**, **`EmptyState`**, **`LoadingSkeleton`**.
- Thiết kế **TRANG CHÍNH MẪU: `/assignments/:assignmentId` (Chi tiết bài tập & Nộp bài)** chạy bằng mock data:
  - Header bài tập (tên lớp, tiêu đề, badge trạng thái, đồng hồ hạn nộp).
  - Khu vực yêu cầu & danh sách tệp đề (kèm kích thước, nút tải).
  - Vùng nộp bài (slot để lắp `MultiFileDropzone` của Bảo — 1–5 tệp, tổng ≤ 50 MiB, thanh tiến độ upload).
  - Bảng **Lịch sử phiên bản nộp (`AttemptNo`, thời gian, dung lượng, `SHA-256` rút gọn, đúng/trễ)** + thẻ **Điểm số `PUBLISHED`**.
- Viết **`docs/UI_GUIDE.md`** ngắn gọn (1 trang: màu, font, spacing, quy tắc dùng card/table/badge/button) để Bảo bám theo ở GĐ 2.
- **Done khi:** Trang `/assignments/:assignmentId` hiển thị mượt, chụp ảnh gửi nhóm duyệt trước 16:00.

#### Bảo — Logic Frontend dùng chung & Backend nhẹ (nhánh `feat/ui-core-bao`, *bàn giao PR trước 16:00 21/12*)
- **Frontend (không chờ CSS của Tiên — dùng markup sạch để GĐ 2 khoác class):**
  - Dựng `src/routes/` (phân quyền `PermissionGate`), `src/stores/` (auth state), `src/api/` (**Axios `withCredentials: true`, tự gắn `X-XSRF-TOKEN`, interceptor đọc `GET /api/v1/time` tính `offset = serverTime - (t0 + RTT/2)`**).
  - Xây **4 component logic dùng chung:** `MultiFileDropzone` (validate 1–5 tệp, đuôi tệp, ≤ 50 MiB, tiến độ upload, tự sinh UUIDv4 `ClientRequestId`), `CountdownTimer` (bù `RTT/2`), `ConfirmDialog`, `ErrorPanel` (hiển thị RFC 7807 `ProblemDetail`).
  - Dựng khung chức năng `/login` và `/classes` (modal tạo lớp / nhập `JoinCode` chạy mock data).
- **Backend nhẹ (độc lập, không cần DB):**
  - `GET /api/v1/time` (trả UTC `serverTime` phục vụ đồng bộ giờ `RTT/2`).
  - `GET /api/v1/admin/system` (trả đĩa trống `data/storage`, LAN IP, cổng `8080`/`8081`, uptime).
- **Done khi:** Mock flow `/login → /classes → /assignments/:id` điều hướng trơn tru; `MultiFileDropzone` validate & sinh `ClientRequestId` chuẩn; `GET /time` & `GET /admin/system` chạy trả JSON thật.

### Mốc kiểm tra GĐ 1 (**16:00–18:00 ngày 21/12/2026**)
- [ ] Merge 4 nhánh vào `main`, không lỗi build Maven/Vite.
- [ ] An demo Flyway `V1` + `V2` chạy sạch trên MySQL `127.0.0.1:3306`.
- [ ] Tiên show ảnh/trình duyệt trang chính mẫu `/assignments/:id` và cả nhóm chốt `docs/UI_GUIDE.md`.
- [ ] Hiệp chạy thử `UdpDiscoveryResponder` (`:8081`) + `GET /api/v1/auth/me` + `NetworkProbeCli`.
- [ ] Bảo confirm `MultiFileDropzone`, `CountdownTimer`, `GET /time`, `GET /admin/system` sẵn sàng ghép.

---

## 5. GIAI ĐOẠN 2 — Hoàn thành trước 20:00 ngày 22/12/2026

> **Mục tiêu GĐ 2:** Nối toàn bộ Frontend ↔ Backend ↔ MySQL thật, hoàn thiện luồng **nộp/tải bài + giao thức HTTP/1.1 + chấm điểm + xuất CSV/ZIP + backup/restore**, chạy **test tải LAN 1 Gbps vs Wi-Fi** và sẵn sàng demo.  
> **Cứng:** **14:00 ngày 22/12 = Feature Freeze** (sau 14:00 không thêm tính năng mới, chỉ fix bug & đo đạc).

### Task chi tiết từng thành viên (GĐ 2: 21/12 18:00 → 22/12 14:00)

#### Hiệp — Core Backend, Giao thức HTTP/1.1 & Tích hợp LAN (`feat/core-lan-hiep`)
- **Assignments & Tệp đề:** CRUD/publish/`PATCH .../lock`/`PATCH .../archive`, upload/xóa tệp đề; download hỗ trợ **`ETag`/`If-None-Match` → `304 Not Modified`** & **`Accept-Ranges`/`Range` → `206 Partial Content`**.
- **Submissions (6 bước tối ưu):** pre-check không mở TX → stream `64 KiB` + SHA-256 1 lượt ra `data/tmp` → Tika `Metadata` → TX ngắn (`ClientRequestId` + `SELECT ... FOR UPDATE` + `AttemptNo`) → **`ATOMIC_MOVE`** → ghi `AuditLogs` + job dọn `data/tmp` > 2 giờ.
- **Grading & Export:** `PUT /submissions/{id}/grade` (`DRAFT`), `POST .../publish` (`PUBLISHED`); **`GET /assignments/{id}/export?type=grades`** (CSV UTF-8 BOM, chống injection `= + - @ \t \r`) & **`type=files`** (ZIP **`Transfer-Encoding: chunked`**, `Deflater.BEST_SPEED`).
- **Hoàn thiện `NetworkProbeCli`** (`tools/net-probe`): test đủ 4 mục (`UDP 8081`, `TCP 8080/3306`, `Keep-Alive`/`304`/`206`/`chunked`, `RTT/2`).
- **Build đóng gói 1 lệnh:** kiểm chứng `build.ps1`/`.sh` → `start.ps1`/`.sh` chạy ổn cả **Windows & macOS** (phục vụ luôn static React từ Spring Boot).

#### An — Tối ưu DB, Audit, Backup/Restore & Tài liệu CSDL (`feat/db-backup-an`)
- **Rà soát hiệu năng DB:** chạy `EXPLAIN` các query nóng (danh sách SV nộp bài cả lớp, lịch sử `AttemptNo`), tinh chỉnh chỉ mục nếu cần; kiểm chứng **`app_user` bị chặn `UPDATE/DELETE` trên `AuditLogs`**.
- **Backup & diễn tập Restore (`TC15`):** hoàn thiện `scripts/backup.ps1`/`.sh` & `restore.ps1`/`.sh` (`mysqldump` + nén `data/storage`, giữ 7 bản), chạy thử khôi phục sang DB/thư mục test và đối chiếu SHA-256 khớp 100%.
- **Backend nhẹ:** viết **`GET /api/v1/subjects`** và **`GET /api/v1/admin/logs`** (phân trang read-only, lọc theo ngày/hành động).
- **Tài liệu:** xuất sơ đồ **ERD** và bảng kiểm chứng **3NF** sạch đẹp cho báo cáo.

#### Tiên — Hoàn thiện giao diện các trang chính & Nối API (`feat/ui-pages-tien`)
- **Nối API thật** cho trang mẫu **`/assignments/:assignmentId`**, lắp `MultiFileDropzone` & `CountdownTimer` của Bảo vào đúng design system (hỗ trợ hiển thị `AttemptNo`, `SHA-256`, `ETag`, tải tệp, lỗi RFC 7807).
- Dựng đúng chuẩn `UI_GUIDE.md` 2 trang nghiệp vụ còn lại:
  - **`/classes/:classId`**: tab **Bài tập** (GV tạo nhanh/mở bài, SV xem trạng thái & hạn) + tab **Thành viên** (hiển thị `JoinCode`, nút copy, loại SV có `ConfirmDialog`).
  - **`/assignments/:assignmentId/submissions`**: bảng theo dõi cả lớp (gồm `Chưa nộp`), lọc trạng thái, ngăn chấm điểm (`DRAFT` → `PUBLISHED`), nút xuất **CSV / tải ZIP**.
- **Backend nhẹ:** viết **`GET /api/v1/classes/{id}/members`** và kiểm tra quyền sở hữu `Classes.TeacherId == currentUser`.
- Responsive check: SV ≥ 360px, GV ≥ 1024px; **tuyệt đối không để sót font/CDN ngoài**.

#### Bảo — Áp Design System, Trang Auth/Classes/Admin & Backend nhẹ (`feat/ui-admin-bao`)
- Áp đúng **`docs/UI_GUIDE.md`** của Tiên vào **`/login`**, **`/classes`**, **`/admin/logs`** (bảng nhật ký + bộ lọc) và **`/admin/system`** (thẻ trạng thái IP LAN, cổng `8080`/`8081`, dung lượng đĩa trống, `serverTime`).
- Hoàn thiện **Modal tạo/sửa bài tập** (chọn hạn nộp, đuôi tệp, đính kèm tệp đề, công bố, khóa/mở khóa) và nối API thật (`VITE_USE_MOCK=false`) cho toàn bộ flow của mình.
- **Backend nhẹ:** viết **`POST /api/v1/classes/join`** (nhập `JoinCode`, kích hoạt lại nếu từng `REMOVED`) và **`DELETE /api/v1/classes/{id}/members/{studentId}`** (chuyển `REMOVED`).
- Rà soát trạng thái UX: `LoadingSkeleton`, `EmptyState`, `ErrorPanel`, `ConfirmDialog`, khóa nút gửi khi đang upload.

---

## 6. Lịch chốt hạ ngày 22/12/2026 (14:00 → 20:00 — Cả 4 người)

| Khung giờ | Hoạt động | Phụ trách |
| :--- | :--- | :--- |
| **14:00 – 15:30** | **Feature Freeze:** Merge toàn bộ 4 nhánh vào `main`, build bản phát hành bằng `scripts/build.*`, chạy end-to-end 1 lượt `ADMIN` → `TEACHER` → `STUDENT` | Cả nhóm (Hiệp điều phối) |
| **15:30 – 17:00** | **Fix bug & Kiểm thử chức năng bắt buộc:** `Login/Lockout`, `JoinCode/REMOVED`, nộp 1–5 tệp, retry `ClientRequestId` (cùng/khác bài), `IsLocked`/quá hạn/`.exe` giả `.pdf`, IDOR `403`, chấm `DRAFT`/`PUBLISHED`, xuất CSV/ZIP, `backup`/`restore` (`TC15`) | Cả nhóm (chia cặp test chéo) |
| **17:00 – 18:15** | **Kiểm thử Mạng & Hiệu năng LAN:** Cấu hình IP tĩnh & tường lửa (`8080`/`8081` mở, **`3306` đóng**); chạy `ipconfig`/`Test-NetConnection` (Windows) hoặc `ipconfig getifaddr en0`/`nc -zv` (macOS); chạy **`NetworkProbeCli`** (`UDP 8081`, `Keep-Alive`, `304`, `206`, `chunked`, `RTT/2`); chạy **k6 đo LAN 1 Gbps vs Wi-Fi** | Hiệp + An (+ Bảo/Tiên chuẩn bị máy khách) |
| **18:15 – 19:30** | Điền số liệu thực nghiệm thật + ERD + ảnh UI vào báo cáo/slide; **tổng duyệt kịch bản demo 10 phút** (dò server bằng UDP → GV tạo bài → 2–3 SV nộp thật → thử chống trùng → chấm & xuất ZIP `chunked`) | Tiên + Bảo (slide/UI), Hiệp + An (demo kỹ thuật) |
| **19:30 – 20:00** | Tag Git `v1.0-demo`, chạy `backup` bản sạch dự phòng trên 1 USB/máy phụ — **Hoàn thành!** | Cả nhóm |

---

## 7. Checklist đồng bộ trước khi bắt tay (tối 20/12)
- [ ] **Hiệp** tạo repo Git, chốt nhánh `main`, đẩy skeleton + `docs/API_CONTRACT.md` + mock data trước **23:30 tối nay**.
- [ ] Cả 4 thành viên cài sẵn **JDK 25 LTS** + **Node.js 22+ LTS** (Tiên, Bảo) + **MySQL 8.0** (An, Hiệp — và cả nhóm nếu muốn chạy full stack).
- [ ] Chuẩn bị **router Wi-Fi riêng** (tắt AP Isolation) + dây cáp **LAN 1 Gbps** cho buổi đo benchmark chiều 22/12.
