# KẾ HOẠCH TRIỂN KHAI ĐỒ ÁN (MÔN LẬP TRÌNH MẠNG MÁY TÍNH): HỆ THỐNG NỘP BÀI TẬP TRỰC TUYẾN QUA MẠNG LAN

> **Định hướng cốt lõi:** Đồ án đi sâu vào **hạ tầng mạng LAN, lập trình Socket (UDP/TCP) và các giao thức tầng Vận chuyển – Ứng dụng** (`HTTP/1.1 Keep-Alive`, `multipart/form-data`, `ETag`/`304`, `Range`/`206`, `chunked`, `UDP Broadcast Discovery`, đồng bộ giờ `RTT/2`, quản lý đồng thời & chịu lỗi mạng), kết hợp **kỹ thuật phần mềm chuẩn chỉnh** (Modular Monolith, 14 bảng MySQL 8.0 chuẩn 3NF, bảo mật RBAC/CSRF) để tạo ra một sản phẩm **chạy local trực tiếp trên cả Windows & macOS, không Docker/Nginx, hiệu năng cao**.

---

## 1. Tổng quan dự án

### Mục tiêu
Xây dựng hệ thống web nộp bài tập chạy hoàn toàn nội bộ trong mạng LAN (**không cần Internet, không cần Docker**) với **2 tiến trình cục bộ** trên máy chủ: **MySQL 8.0** (`127.0.0.1:3306`) và **1 file JAR Spring Boot** (`0.0.0.0:8080` TCP + `:8081` UDP).

- **Mục tiêu hạ tầng & lập trình mạng (trọng tâm môn học):**
  - Thiết kế và vận hành hạ tầng mạng LAN cô lập (IPv4 `/24`, gateway, subnet, cô lập cổng CSDL, cấu hình tường lửa đa nền tảng Windows/macOS, tránh AP Isolation).
  - Cài đặt và kiểm chứng bằng **code lập trình mạng thực tế**: **HTTP/1.1 Persistent Connection (`Keep-Alive`)**, streaming `multipart/form-data` không nghẽn RAM, `ETag`/`304`, `Range`/`206`, `Transfer-Encoding: chunked`, **`DatagramSocket` UDP Broadcast Discovery (`:8081`)** kèm **CLI kiểm chứng giao thức (`NetworkProbeCli`)**, đồng bộ thời gian kiểu **SNTP (`RTT/2`)** và **Idempotency tầng ứng dụng (*End-to-End Argument*)**.
  - Kiểm soát đồng thời (thread pool, backpressure, tách pha I/O mạng khỏi DB pool) và xử lý lỗi đứt kết nối/timeout an toàn.
- **Mục tiêu kỹ thuật phần mềm (để sản phẩm chạy thật, bền & sạch):**
  - Kiến trúc Modular Monolith 4 lớp rõ ràng, phân quyền 3 vai trò (`ADMIN`, `TEACHER`, `STUDENT`) chặt chẽ chống IDOR, CSDL MySQL 8.0 gồm **14 bảng chuẩn 3NF (0 khóa ngoại vòng)**, kiểm tra toàn vẹn SHA-256 một lượt, chống nộp trùng, xuất CSV/ZIP tốc độ cao và sao lưu/khôi phục kiểm chứng được.

### Phạm vi thực hiện
| Trong phạm vi | Ngoài phạm vi |
| :--- | :--- |
| Hạ tầng LAN nội bộ (IPv4 `/24`, IP tĩnh, tường lửa cổng `8080`/`8081`, cô lập `3306`) | Truy cập từ Internet, tên miền công cộng, dịch vụ đám mây |
| Lập trình **`UDP Broadcast Discovery` (`:8081`)** & công cụ CLI `NetworkProbeCli` kiểm chứng TCP/UDP/HTTP | Docker, Kubernetes, Nginx riêng, Redis, Message Queue |
| Tối ưu giao thức HTTP/1.1 (`Keep-Alive`, `gzip` chọn lọc, `ETag`/`304`, `Range`/`206`, `chunked`, `Date` bù trễ `RTT/2`) | Ứng dụng di động (Android/iOS native) |
| Đăng nhập, đăng xuất, đổi mật khẩu, phân quyền 3 vai trò (`ADMIN`, `TEACHER`, `STUDENT`) | Kiểm tra đạo văn tự động |
| Quản trị tài khoản (tạo tay + script seed demo), chuẩn hóa & gộp danh mục môn học (`Subjects`) | Tích hợp hệ thống quản lý đào tạo của trường |
| Lớp học (`JoinCode`, `ACTIVE`/`REMOVED`), bài tập nhiều tệp đề, khóa/mở khóa nhận bài thủ công | Tự động gửi email ra ngoài mạng LAN |
| Nộp 1–5 tệp/lần (tổng ≤ 50 MiB), chống nộp trùng (`ClientRequestId`), lịch sử phiên bản & `RevisionRequests` | Import CSV danh sách SV (mở rộng sau) |
| Chấm điểm `DRAFT`/`PUBLISHED`, xuất CSV và tải ZIP theo luồng, thông báo nội bộ cho SV | Server tự giải nén tệp `.zip` sinh viên nộp |
| Nhật ký `AuditLogs`, sao lưu & diễn tập khôi phục, **đo tải thực nghiệm LAN 1 Gbps vs Wi-Fi (k6 + CLI)** | Triển khai IPv6 diện rộng (hướng mở rộng) |

### Quy mô & Tổ chức nhóm
- **Quy mô mục tiêu:** 1 lớp ~40 sinh viên (chịu tốt 100 kết nối TCP đồng thời), 1–5 tệp mỗi lần nộp (tổng ≤ 50 MiB), chạy trực tiếp trên 1 PC/laptop làm máy chủ LAN (hỗ trợ **Windows & macOS**).
- **Môi trường local chuẩn:** **JDK 25 LTS**, Node.js 22+ LTS (chỉ cần lúc build giao diện), MySQL 8.0.

| Vai trò | Trách nhiệm chính | Sản phẩm bàn giao |
| :--- | :--- | :--- |
| **Trưởng nhóm & Tài liệu** | Kế hoạch sprint, quản lý backlog, tổng hợp báo cáo hạ tầng mạng, giao thức & slide | Kế hoạch, biên bản, báo cáo, slide |
| **Lập trình Mạng & Hạ tầng LAN** | Thiết kế IP/subnet/tường lửa, **cài đặt `UdpDiscoveryResponder` (`:8081`) & `NetworkProbeCli`**, tối ưu HTTP/1.1 headers & Tomcat pool, đo **LAN 1 Gbps vs Wi-Fi** bằng k6/CLI | Sơ đồ mạng & ánh xạ TCP/IP, mã socket UDP/CLI, báo cáo benchmark mạng |
| **Backend & CSDL** | 14 bảng MySQL 8.0 chuẩn 3NF, Flyway, API REST, upload/download stream, SHA-256, CSV/ZIP, RBAC, Audit | Mã backend, ERD, tài liệu API, Flyway SQL |
| **Frontend & UI** | Giao diện 3 vai trò (offline 100%), validate client, tiến độ upload, đồng bộ giờ `RTT/2`, thông báo | Wireframe, mã React, hướng dẫn sử dụng |

---

## 2. Hạ tầng mạng LAN, Giao thức & Kiến trúc hệ thống

### Mô hình hạ tầng mạng LAN (Client–Server trực tiếp, Zero extra hop)
```text
             [Router Wi-Fi / Switch LAN 1 Gbps — Gateway: 192.168.1.1/24]
                        │                                    │
          ┌─────────────┴─────────────┐        ┌─────────────┴─────────────┐
          │ Máy khách SV / GV / CLI   │        │ Máy chủ cục bộ            │
          │ 192.168.1.11 .. 200       │        │ 192.168.1.10 (IP tĩnh)    │
          └─────────────┬─────────────┘        └─────────────┬─────────────┘
                        │  HTTP/1.1 Keep-Alive (TCP :8080)   │
                        │  + UDP Broadcast Discovery (:8081) ▼
                        └──────────────────────► Spring Boot 4 (0.0.0.0:8080)
                                                 ├── Static React (gzip, immutable)
                                                 ├── REST API (/api/v1/**)
                                                 ├── UDP Discovery Responder (:8081)
                                                 ├──► MySQL 8.0 (CHỈ 127.0.0.1:3306)
                                                 └──► Đĩa cục bộ (data/tmp -> data/storage)
```

> **Vì sao bỏ Docker và Nginx khi chạy local?**
> - **Nhanh hơn:** Bỏ 1 chặng sao chép byte qua proxy trung gian khi upload/download 50 MiB và bỏ chi phí ảo hóa filesystem của Docker Desktop.
> - **Gọn hơn cho lập trình mạng:** Tiếp xúc trực tiếp socket lắng nghe của Tomcat (`0.0.0.0:8080`) và `DatagramSocket` (`0.0.0.0:8081`), không bị lớp NAT/bridge của Docker che khuất địa chỉ IP thật hay chặn gói **UDP Broadcast** trên LAN.
> - **Đơn giản & an toàn hơn:** Không dính CORS (cùng origin `http://IP:8080`), `Files.move(..., ATOMIC_MOVE)` trên cùng phân vùng đĩa đạt tốc độ O(1).

### Ánh xạ 4 tầng TCP/IP trong đồ án
| Tầng TCP/IP | Giao thức / Cơ chế cài đặt | Vai trò kỹ thuật & cách kiểm chứng |
| :--- | :--- | :--- |
| **4. Ứng dụng** | **HTTP/1.1** (`Keep-Alive`, `multipart/form-data`, `gzip` chọn lọc, `ETag`/`304`, `Range`/`206`, `chunked`, `Date`), JSON, RFC 7807 `ProblemDetail`, Cookie/CSRF | Nộp/tải tệp theo luồng, cache 0 byte payload, nối tiếp tải khi rớt Wi-Fi, stream ZIP không cần biết trước `Content-Length`, đồng bộ giờ kiểu **SNTP (`RTT/2`)** |
| **3. Vận chuyển** | **TCP** (`:8080` web/API, `:3306` DB nội bộ) & **UDP** (`:8081` discovery) | Lập trình song song **TCP** (kết nối tin cậy, flow control, timeout, partial transfer) và **UDP `DatagramSocket`** (header 8 byte, broadcast, không bắt tay, tự xử lý retry/timeout) |
| **2. Mạng** | **IPv4** (subnet `/24`, IP tĩnh `192.168.1.10`, loopback `127.0.0.1`), **ICMP** | Thiết kế không gian địa chỉ LAN cô lập, phân tách bind LAN (`0.0.0.0:8080`) vs loopback (`127.0.0.1:3306`), kiểm tra thông mạch bằng `ping`/TTL |
| **1. Liên kết dữ liệu** | **Ethernet (802.3)** / **Wi-Fi (802.11)**, **ARP** | Phân giải IP → MAC trong cùng broadcast domain (`arp -a`); tránh **AP Isolation**; so sánh băng thông & độ trễ thực tế giữa **cáp LAN 1 Gbps và Wi-Fi** |

### Ma trận cổng mạng, Bind Address & Tường lửa (*Least Exposure*)
| Cổng / Giao thức | Bind Address | Tường lửa (Windows / macOS) | Mục đích |
| :--- | :--- | :--- | :--- |
| **TCP `8080`** | `0.0.0.0` | **Mở Inbound LAN (Private)** | Web React tĩnh + REST API HTTP/1.1 |
| **UDP `8081`** | `0.0.0.0` | **Mở Inbound LAN (Private)** | Trả lời broadcast tìm IP máy chủ (`DISCOVER_ASSIGNMENT_LAN`) |
| **TCP `3306`** | `127.0.0.1` | **ĐÓNG tuyệt đối với LAN** | Kết nối nội bộ Spring Boot → MySQL 8.0 (chống lộ CSDL ra mạng) |

### Công nghệ chuẩn hóa
| Hạng mục | Công nghệ chốt | Lý do chọn |
| :--- | :--- | :--- |
| **Lập trình mạng** | `java.net.DatagramSocket` (UDP), `java.net.Socket` / `HttpClient` (CLI test), Spring Web MVC (TCP/HTTP/1.1) | Cài đặt trực tiếp cơ chế Socket UDP/TCP & kiểm chứng giao thức bằng code Java thuần, **không thêm thư viện thừa** |
| **Backend** | **Java 25 LTS, Spring Boot 4.x** (Web MVC, Security, Data JPA, `JdbcClient`, Validation), Flyway | Bản LTS & Spring Boot hiện hành hỗ trợ tốt Java 25; dùng `JdbcClient`/JPQL projection cho truy vấn nóng để tránh N+1 |
| **Web Server** | Tomcat nhúng + **Virtual Threads** (`JDK 25`) | Không còn lỗi *pinning* `synchronized` (đã sửa từ JDK 24); xử lý gọn nhẹ hàng trăm kết nối I/O/upload đồng thời |
| **Cơ sở dữ liệu** | MySQL 8.0 local (InnoDB, `utf8mb4_0900_as_ci`) | Chuẩn 3NF, khóa dòng `SELECT ... FOR UPDATE`, CHECK chuẩn, **phân biệt đúng dấu tiếng Việt** |
| **Xác thực** | **Server-side Session (`HttpSession`)** + **BCrypt (cost 10)** + CSRF | 0 query DB mỗi request xác thực; thu hồi phiên tức thì khi khóa/reset/đổi mật khẩu; chịu tải 40 SV login cùng lúc |
| **Frontend (Offline)** | React 19, TypeScript, Vite, Tailwind CSS, shadcn/ui, Axios | Build tĩnh thẳng vào backend; **không dùng CDN/Google Fonts** để tải nhanh và chạy offline 100% |
| **Xử lý tệp** | `java.nio` + `DigestOutputStream`, Apache Tika (kèm `Metadata`), Commons CSV, `java.util.zip` | Băm SHA-256 **1 lượt stream**, nhận diện đúng file Office OOXML, nén ZIP `BEST_SPEED` |
| **Kiểm thử** | JUnit 5 + Testcontainers/MySQL local, Vitest, Playwright (smoke), **k6**, **`NetworkProbeCli`**, `curl` | Kiểm thử nghiệp vụ, tích hợp DB, E2E, giao thức TCP/UDP/HTTP và hiệu năng tải thật trên LAN |

### Cấu hình hạ tầng mạng & hiệu năng (`application.yml` & JVM)
- **Mạng & Tomcat:**
  - `server.address: 0.0.0.0`, `server.port: 8080` *(MySQL giữ `bind-address = 127.0.0.1`)*
  - `server.tomcat.keep-alive-timeout: 60s`, `server.tomcat.max-keep-alive-requests: 200` (giảm chi phí bắt tay TCP 3 bước)
  - `spring.threads.virtual.enabled: true` (Java 25 LTS — tối ưu I/O đồng thời khi 40–100 kết nối đọc/ghi tệp; HikariCP pool 20 vẫn bảo vệ MySQL khỏi quá tải)
  - `server.tomcat.accept-count: 100`
  - `server.connection-timeout: 180s` (chống rớt khi upload 50 MiB qua Wi-Fi đông)
- **Upload theo luồng & Backpressure:**
  - `spring.servlet.multipart.max-file-size: 50MB`, `max-request-size: 55MB` (chừa overhead multipart boundary)
  - `spring.servlet.multipart.file-size-threshold: 1MB` (tệp > 1 MiB tự spill xuống đĩa tạm, không nhồi RAM heap JVM)
- **Nén HTTP có chọn lọc & Caching:**
  - `server.compression.enabled: true` **chỉ áp dụng cho `application/json`, `text/html`, `text/css`, `application/javascript`** (không nén lại `.pdf`, `.zip`, `.docx`, `.png` vốn đã nén sẵn).
  - `/assets/**`: `Cache-Control: public, max-age=31536000, immutable`; `index.html`: `no-cache`.
- **Database Pool & JPA (tránh nghẽn khi mạng chậm):**
  - HikariCP: `maximum-pool-size: 20`, `minimum-idle: 5`, `connection-timeout: 10000`.
  - `spring.jpa.open-in-view: false` *(bắt buộc — tuyệt đối không giữ connection DB khi stream HTTP)*, `hibernate.jdbc.batch_size: 50`.
- **JVM flags:** `-Xms512m -Xmx1g -XX:+UseG1GC`.

### Tổ chức mã nguồn (Monorepo — 9 gói nghiệp vụ + `common` + `tools/net-probe`)
Mỗi gói nghiệp vụ trong `apps/backend` tuân theo 4 lớp nhất quán: `controller → service → repository → entity` (DTO dùng Java `record`).

```text
assignment-lan-system/
├── apps/
│   ├── backend/                         # Java 25 LTS + Spring Boot 4 (TCP :8080, UDP :8081)
│   │   ├── pom.xml
│   │   └── src/main/
│   │       ├── java/com/lan/assignment/
│   │       │   ├── auth/                # HttpSession, BCrypt, CSRF, rate-limit login
│   │       │   ├── user/                # Quản lý tài khoản (ADMIN)
│   │       │   ├── subject/             # Danh mục, chuẩn hóa & gộp môn học
│   │       │   ├── classroom/           # Lớp học, JoinCode, ClassMembers
│   │       │   ├── assignment/          # Bài tập, đuôi tệp, tệp đề (AssignmentFiles)
│   │       │   ├── submission/          # Stream 1–5 tệp, SHA-256, ClientRequestId, RevisionRequests
│   │       │   ├── grading/             # Chấm nháp/công bố, xuất CSV & ZIP (BEST_SPEED)
│   │       │   ├── notification/        # Thông báo gửi SV & ReadAt
│   │       │   ├── audit/               # Nhật ký AuditLogs & trạng thái máy chủ
│   │       │   └── common/              # ProblemDetail, Storage, Tika, ServerTime, UdpDiscoveryResponder
│   │       └── resources/
│   │           ├── application.yml
│   │           ├── static/              # Output build React (được script build copy vào)
│   │           └── db/migration/        # Flyway V1..V4 cho 14 bảng MySQL 8.0
│   └── frontend/                        # React 19 + TypeScript + Vite (offline 100%)
│       ├── package.json
│       └── src/
│           ├── api/                     # Axios (withCredentials, X-XSRF-TOKEN, RTT/2 sync)
│           ├── components/common/       # AppShell, PermissionGate, DataTable, Dropzone, Timer
│           ├── features/                # auth, admin, classes, assignments, submissions, grading, notifications
│           ├── layouts/
│           ├── routes/
│           └── stores/                  # Trạng thái user đăng nhập & badge chưa đọc
├── tools/
│   └── net-probe/                       # CLI Java thuần (NetworkProbeCli): test UDP discovery, TCP RTT,
│                                        # HTTP Keep-Alive, ETag 304, Range 206, Chunked & Clock Offset
├── data/                                # (gitignored) Kho dữ liệu cục bộ trên cùng ổ đĩa
│   ├── tmp/                             # Tệp đang upload dở (dọn tệp cũ > 2 giờ)
│   ├── storage/                         # Kho tệp chính ({yyyy}/{mm}/{uuid})
│   └── backups/                         # Bản sao lưu SQL + nén storage (giữ 7 bản gần nhất)
├── scripts/
│   ├── setup-db.sql                     # Tạo DB, user migration_admin & app_user
│   ├── build.ps1 / build.sh             # Build frontend -> copy static -> mvnw package (Windows & macOS)
│   ├── start.ps1 / start.sh             # Chạy JAR với cấu hình local & JVM flags
│   ├── backup.ps1 / backup.sh           # mysqldump + nén data/storage vào data/backups
│   └── restore.ps1 / restore.sh         # Khôi phục kiểm chứng backup
└── docs/                                # Sơ đồ mạng LAN, ánh xạ TCP/IP, ERD, báo cáo test & benchmark
```

> **Đa nền tảng (Windows & macOS):** Dùng Maven Wrapper (`mvnw.cmd` / `./mvnw`), xử lý đường dẫn bằng `java.nio.file.Path` (không nối chuỗi `\` hoặc `/`), và giữ tên tệp/import khớp chính xác hoa–thường.

---

## 3. Phân quyền hệ thống (RBAC) — Đã đồng nhất

| Chức năng | `ADMIN` | `TEACHER` | `STUDENT` |
| :--- | :--- | :--- | :--- |
| Đăng nhập, đăng xuất, đổi mật khẩu, xem hồ sơ (`/me`) | Có | Có | Có |
| Tạo / khóa / mở khóa / đặt lại mật khẩu tài khoản (`Users`) | Có | Không | Không |
| Quản lý, chuẩn hóa & gộp danh mục môn học (`Subjects`) | Có | Chọn / thêm khi tạo lớp | Không |
| Tạo, sửa, lưu trữ lớp học & quản lý `JoinCode` | Chỉ xem / lưu trữ | Lớp của mình | Không |
| Tham gia lớp bằng `JoinCode` | Không | Không | Có |
| Xem danh sách thành viên, loại SV khỏi lớp | Chỉ xem | Lớp của mình | Không |
| Tạo, sửa, công bố, khóa/mở khóa, lưu trữ bài tập & tệp đề | Không | Lớp của mình | Chỉ xem bài đã `PUBLISHED` |
| Nộp bài, nộp lại (1–5 tệp) & xem lịch sử lần nộp | Không | Xem cả lớp | **Chỉ bài của mình** |
| Tải tệp đề bài & tệp bài nộp | Không | Tệp lớp mình | Tệp đề & **bài của mình** |
| Yêu cầu SV nộp lại với hạn riêng (`RevisionRequests`) | Không | Lớp của mình | Nộp lại theo yêu cầu |
| Chấm điểm nháp (`DRAFT`), công bố (`PUBLISHED`), xuất CSV/ZIP | Không | Lớp của mình | Chỉ xem điểm đã `PUBLISHED` |
| Gửi thông báo lớp (`CLASS_NOTICE`) | Không | Lớp của mình | Không |
| Đọc thông báo & đánh dấu đã đọc (`ReadAt`) | Không | Không | Thông báo gửi cho mình |
| Xem nhật ký hoạt động (`AuditLogs`) & trạng thái máy chủ | Toàn hệ thống | Không | Không |

> **Kiểm tra sở hữu bắt buộc ở tầng Service:** `Classes.TeacherId == currentUser.UserId` (GV); `ClassMembers(ClassId, UserId).Status == ACTIVE` (SV); `Submissions.StudentId == currentUser.UserId` (SV xem/tải bài mình). Truy cập trái phép trả `403 Forbidden` và ghi `ACCESS_DENIED` vào `AuditLogs`. *(Chỉ `ADMIN` xem `AuditLogs`, và chỉ `STUDENT` nhận thông báo — khi 40 SV nộp đồng thời không tạo 40 bản ghi notification làm nghẽn DB.)*

---

## 4. Đặc tả chức năng & Quy tắc nghiệp vụ

### FC-01: Xác thực, tài khoản & quản trị
- **FC-01.01 (Auth):** `HttpSession` + cookie `HttpOnly`, `SameSite=Lax` (**không bật `Secure`** khi chạy HTTP nội bộ LAN) + CSRF (`X-XSRF-TOKEN`). Băm **BCrypt (cost 10)**; sai 5 lần liên tiếp khóa 5 phút (`LockedUntil`) + rate-limit RAM (`20 req/phút/IP`, `10 req/phút/username`). `MustChangePassword = true` ép đổi mật khẩu lần đầu. Đổi/khóa/reset lập tức **hủy toàn bộ session hiện hành** của user.
- **FC-01.02 (Users):** `ADMIN` tạo tài khoản `TEACHER`/`STUDENT` với mật khẩu tạm ngẫu nhiên (chỉ hiện 1 lần), khóa/mở khóa `IsActive` (không được khóa `ADMIN` cuối cùng), reset mật khẩu. (40 SV demo seed sẵn bằng SQL script.)
- **FC-01.03 (Subjects & Giám sát):** `ADMIN` xem, thêm, sửa chuẩn hóa & **gộp môn trùng** (`merge`: chuyển `Classes.SubjectId` sang môn đích rồi xóa môn nguồn trong 1 transaction). Xem `AuditLogs` (chỉ đọc, phân trang) và trạng thái máy chủ (đĩa trống `data/storage`, IP LAN, cổng đang mở, `serverTime`, lần backup gần nhất).

### FC-02: Lớp học & Thành viên
- **FC-02.01 (Classes):** `TEACHER` tạo/sửa/lưu trữ (`PATCH .../archive`) lớp; chọn môn hoặc thêm nhanh môn mới (trim + gộp khoảng trắng). Sinh `JoinCode` 8 ký tự ngẫu nhiên duy nhất. Lớp `ARCHIVED` ngừng nhận thành viên và bài nộp mới (vẫn xem/xuất dữ liệu cũ).
- **FC-02.02 (Members):** `STUDENT` nhập `JoinCode` để vào lớp (`Status = ACTIVE`); nếu từng `REMOVED` và còn mã lớp `ACTIVE` thì kích hoạt lại `ACTIVE`. `TEACHER` loại SV → chuyển `REMOVED` + ghi `RemovedAt` (giữ nguyên bài đã nộp).

### FC-03: Bài tập & Tệp đề
- **FC-03.01 (Assignments):** Vòng đời `DRAFT → PUBLISHED → ARCHIVED` (`PATCH .../archive`). Công bố yêu cầu `DueAt` ở tương lai (`LateUntil > DueAt` nếu có). Khóa/mở khóa thủ công qua `PATCH .../lock` (`{ "locked": true|false }`). Đã có bài nộp thì **chỉ được đổi hạn**; đổi hạn khi bài `PUBLISHED` tự bắn `DEADLINE_CHANGED`.
- **FC-03.02 (AssignmentFiles & Extensions):** Đính kèm nhiều tệp đề (lưu `Sha256`). Đuôi tệp riêng lưu trong `AssignmentAllowedExtensions` (để trống = whitelist chung server: `pdf, doc, docx, xls, xlsx, ppt, pptx, txt, md, csv, zip, java, py, c, cpp, sql, png, jpg`).

### FC-04: Nộp bài, Phiên bản & Yêu cầu nộp lại
- **FC-04.01 (Submit):** Kiểm tra `ACTIVE`, `PUBLISHED`, `IsLocked = false`, đĩa `data/storage` trống ≥ 5 GB. **Thứ tự xét hạn theo giờ server:** (1) nếu có `RevisionRequest` chưa hoàn thành → cho nộp khi `now <= RevisionRequest.DueAt` (vượt được `LateUntil` chung); (2) ngược lại → `now <= (LateUntil ?? DueAt)`. Stream 1–5 tệp (tổng ≤ 50 MiB), tính `Sha256` 1 lượt, kiểm tra Tika kèm tên tệp gốc, chống trùng `ClientRequestId`, lưu `DueAtSnapshot` và tăng `AttemptNo`.
- **FC-04.02 (History & Download):** `GET /api/v1/assignments/{id}/submissions` trả toàn lớp cho `TEACHER` (gồm `Chưa nộp`), và **chỉ bài của chính `currentUser.UserId` cho `STUDENT`** (chặn IDOR). Tải tệp hỗ trợ **`ETag`/`If-None-Match` (`304`)**, **`Accept-Ranges`/`Range` (`206`)**, `Content-Length`, `nosniff`, vừa stream vừa đối chiếu SHA-256 trên đĩa.
- **FC-04.03 (RevisionRequests):** `TEACHER` tạo hạn nộp lại riêng cho **cả SV đã nộp** (tùy chọn `sourceSubmissionId`) **lẫn SV chưa nộp** cần gia hạn riêng. Tự bắn `REVISION_REQUESTED`. Khi SV nộp xong, gán `Submissions.RevisionRequestId`.

### FC-05: Chấm điểm, Xuất dữ liệu & Thông báo
- **FC-05.01 (Grades):** `TEACHER` chấm điểm `0..10` và nhận xét (`DRAFT`); gọi `publish` mới chuyển `PUBLISHED` (ghi `PublishedAt`) và bắn `GRADE_PUBLISHED`.
- **FC-05.02 (Export):**
  - `CSV`: Stream UTF-8 BOM, chống CSV Injection (`=`, `+`, `-`, `@`, `\t`, `\r`). Xuất 1 dòng/SV theo `AttemptNo` lớn nhất, kèm `LatestPublishedScore` nếu lần mới chưa chấm.
  - `ZIP`: Stream bằng `Transfer-Encoding: chunked` và `ZipOutputStream` mức **`Deflater.BEST_SPEED`** (tối ưu CPU gấp nhiều lần), đặt tên `{StudentCode}_{FullNameNoSign}/{SanitizedName}`, tự đánh số `(2)` nếu trùng tên.
- **FC-05.03 (Notifications):** `TEACHER` gửi `CLASS_NOTICE` cho SV `ACTIVE`; hệ thống tự tạo thông báo khi công bố bài, đổi hạn, yêu cầu nộp lại, công bố điểm. SV vào lớp **sau** khi bài đã công bố không nhận lại thông báo cũ.

---

## 5. Danh sách API (`/api/v1`) & Đặc tả giao thức HTTP/1.1

Mọi lỗi trả chuẩn RFC 7807 `ProblemDetail` (`400, 401, 403, 404, 409, 413, 415, 423, 429, 507`).

| Nhóm | Method & Endpoint | Vai trò | Ghi chú |
| :--- | :--- | :--- | :--- |
| **1. Auth & Time** | `POST /auth/login`, `/logout`, `/change-password`, `GET /auth/me`, `GET /time` | Tất cả | Session cookie + CSRF; **đã bỏ `/refresh`**; đồng bộ giờ `RTT/2` |
| **2. Admin** | `GET/POST /admin/users`, `PATCH .../status`, `POST .../reset-password` | `ADMIN` | Quản lý tài khoản |
| | `GET/POST /admin/subjects`, `PUT .../subjects/{id}`, `POST .../merge` | `ADMIN` | Chuẩn hóa & gộp môn trùng |
| | `GET /admin/logs`, `GET /admin/system` | `ADMIN` | `AuditLogs` & trạng thái máy chủ |
| **3. Classes** | `GET/POST /classes`, `GET/PUT /classes/{id}`, `PATCH /classes/{id}/archive` | `TEACHER` (`GET`: cả `STUDENT`) | Thống nhất `PATCH .../archive` |
| | `POST /classes/join` | `STUDENT` | Nhập `JoinCode` |
| | `GET /classes/{id}/members`, `DELETE /classes/{id}/members/{studentId}` | `TEACHER` (`ADMIN` chỉ `GET`) | `REMOVED` không xóa bài cũ |
| **4. Assignments** | `GET/POST /classes/{id}/assignments`, `GET/PUT /assignments/{id}` | `TEACHER`, `STUDENT` (lọc quyền) | `GET` trả kèm tệp đề |
| | `POST /assignments/{id}/publish`, `PATCH .../lock`, `PATCH .../archive` | `TEACHER` | `lock` nhận `{ "locked": bool }` |
| | `POST/DELETE /assignments/{id}/files`, `GET /assignment-files/{fileId}/download` | `TEACHER` (tải: cả `STUDENT` lớp) | Hỗ trợ `ETag`/`304` & `Range`/`206` |
| **5. Submissions** | `POST /assignments/{id}/submissions` | `STUDENT` | `multipart/form-data`, 1–5 tệp + `ClientRequestId` |
| | `GET /assignments/{id}/submissions`, `GET /my-submissions` | `TEACHER`, `STUDENT` (tự lọc) | Chống IDOR |
| | `POST /assignments/{id}/students/{studentId}/revision-requests` | `TEACHER` | Hỗ trợ cả SV đã nộp & chưa nộp |
| | `GET /submission-files/{fileId}/download` | `TEACHER` (lớp), `STUDENT` (mình) | `ETag`/`304`, `Range`/`206` |
| **6. Grading & Export** | `PUT /submissions/{id}/grade`, `POST .../grade/publish` | `TEACHER` | Chấm nháp / công bố |
| | `GET /assignments/{id}/export?type=grades\|files` | `TEACHER` | Stream CSV / ZIP `chunked` |
| **7. Notifications** | `POST /classes/{id}/notifications` | `TEACHER` | Gửi `CLASS_NOTICE` |
| | `GET /notifications`, `GET /notifications/unread-count`, `PATCH .../{id}/read` | `STUDENT` | Danh sách, badge, `ReadAt` |

### Bảng HTTP Headers & đặc trưng giao thức bắt buộc
| Header / Cơ chế | Chiều | Giá trị & ý nghĩa giao thức |
| :--- | :--- | :--- |
| `Connection: keep-alive` | Hai chiều | Giữ kết nối TCP (`60s`, tối đa `200` req/conn) giảm bắt tay 3 bước |
| `Content-Encoding: gzip` | Server → Client | Chỉ nén JSON/HTML/CSS/JS; bỏ qua tệp nhị phân đã nén |
| `ETag` / `If-None-Match` → **`304`** | Hai chiều | Dùng SHA-256 làm `ETag`; tải lại tệp trả `304 Not Modified` (0 byte payload) |
| `Accept-Ranges` / `Range` → **`206`** | Hai chiều | Tải từng phần / nối tiếp tệp lớn khi mạng Wi-Fi rớt giữa chừng |
| `Transfer-Encoding: chunked` | Server → Client | Stream ZIP nén cả lớp theo từng mảnh, không cần nạp hết vào RAM |
| `Date` + `GET /api/v1/time` | Server → Client | Đồng bộ `CountdownTimer` theo giờ server bù trễ `RTT/2` |
| `Set-Cookie` / `X-XSRF-TOKEN` | Hai chiều | `HttpOnly; SameSite=Lax` (không `Secure` trên HTTP LAN) + chống CSRF |
| `Content-Disposition` | Server → Client | `attachment; filename*=UTF-8''...` (RFC 5987, giữ đúng tên tiếng Việt) |

---

## 6. Thiết kế Frontend (Offline 100%)

| Route | Vai trò | Màn hình chính |
| :--- | :--- | :--- |
| `/login`, `/change-password`, `/me` | Tất cả | Đăng nhập, bắt buộc đổi mật khẩu lần đầu, hồ sơ cá nhân |
| `/notifications` | `STUDENT` | Danh sách thông báo, lọc chưa đọc, mở thẳng bài tập & đánh dấu `ReadAt` |
| `/admin/users` | `ADMIN` | Quản lý tài khoản (tạo tay `TEACHER`/`STUDENT`, khóa/mở khóa, reset) |
| `/admin/subjects` | `ADMIN` | Danh sách, thêm, sửa chuẩn hóa & gộp môn học trùng |
| `/admin/logs`, `/admin/system` | `ADMIN` | Tra cứu `AuditLogs` & đĩa trống, IP LAN, cổng đang mở, backup gần nhất |
| `/classes` | `TEACHER`, `STUDENT` | Danh sách lớp; `TEACHER` tạo lớp, `STUDENT` nhập `JoinCode` |
| `/classes/:classId` | `TEACHER`, `STUDENT` | 3 tab: **Bài tập**, **Thành viên** (GV xem `JoinCode`, loại SV), **Thông báo lớp** |
| `/assignments/:assignmentId` | `TEACHER`, `STUDENT` | Chi tiết đề + tệp đề; SV kéo thả 1–5 tệp, xem `AttemptNo`, điểm `PUBLISHED`, yêu cầu nộp lại |
| `/assignments/:assignmentId/submissions` | `TEACHER` | Bảng cả lớp (gồm `Chưa nộp`), lọc trạng thái, ngăn chấm điểm, tạo `RevisionRequest`, xuất CSV/ZIP |

**Lưu ý UX & hiệu năng:** Đóng gói font cục bộ/hệ thống (**0 CDN / 0 Google Fonts**); `CountdownTimer` bù trễ `RTT/2`; `MultiFileDropzone` kiểm tra client (1–5 tệp, đuôi tệp, ≤ 50 MiB), sinh UUIDv4 `ClientRequestId`, hiển thị tiến độ upload, khóa nút gửi khi đang tải. Giao diện WCAG AA, đủ 3 trạng thái (`Skeleton`, `EmptyState`, `ErrorPanel`), thao tác quan trọng qua `ConfirmDialog`.

---

## 7. Thiết kế CSDL (MySQL 8.0 — 14 bảng chuẩn 3NF, không khóa ngoại vòng)

Collation mặc định DB: **`utf8mb4_0900_as_ci`** (phân biệt dấu tiếng Việt, không phân biệt hoa/thường). Thời gian lưu UTC `DATETIME(3)`.

1. **`Users`** — `UserId` (PK), `Username` (VARCHAR(50) NN UK ASCII), `PasswordHash` (VARCHAR(255) NN), `FullName` (VARCHAR(100) NN), `Role` (VARCHAR(10) NN), `StudentCode` (VARCHAR(20) NULL UK), `Email` (VARCHAR(120) NULL), `IsActive`, `MustChangePassword`, `FailedLoginCount`, `LockedUntil`, `CreatedAt`. `CHECK (Role IN ('ADMIN','TEACHER','STUDENT'))`, `CHECK ((Role='STUDENT' AND StudentCode IS NOT NULL) OR (Role<>'STUDENT' AND StudentCode IS NULL))`.
2. **`Subjects`** — `SubjectId` (PK), `SubjectName` (VARCHAR(100) NN UK, `utf8mb4_0900_as_ci`).
3. **`Classes`** — `ClassId` (PK), `TeacherId` (FK → `Users`), `SubjectId` (FK → `Subjects`), `ClassName`, `Description`, `JoinCode` (UK), `Status` (`ACTIVE`/`ARCHIVED`), `CreatedAt`.
4. **`ClassMembers`** — PK ghép (`ClassId`, `StudentId`), `Status` (`ACTIVE`/`REMOVED`), `JoinedAt`, `RemovedAt`.
5. **`Assignments`** — `AssignmentId` (PK), `ClassId` (FK), `Title`, `Description`, `Status` (`DRAFT`/`PUBLISHED`/`ARCHIVED`), `IsLocked`, `DueAt`, `LateUntil` (`CHECK LateUntil IS NULL OR LateUntil > DueAt`), `PublishedAt`, `CreatedAt`, `UpdatedAt`.
6. **`AssignmentAllowedExtensions`** — PK ghép (`AssignmentId`, `Extension`).
7. **`AssignmentFiles`** — `AssignmentFileId` (PK), `AssignmentId` (FK), `OriginalName`, `StorageKey` (UK), `SizeBytes` (`> 0`), `Sha256` (`CHAR(64)`), `CreatedAt`.
8. **`RevisionRequests`** — `RevisionRequestId` (PK), `AssignmentId` (FK), `StudentId` (FK), `SourceSubmissionId` (NULL), `DueAt`, `Reason`, `RequestedAt`. *(Hoàn thành khi có `Submissions.RevisionRequestId` trỏ tới — **0 khóa ngoại vòng**.)*
9. **`Submissions`** — `SubmissionId` (PK), `AssignmentId` (FK), `StudentId` (FK), `AttemptNo`, `ClientRequestId` (`CHAR(36)`), `SubmittedAt`, `DueAtSnapshot`, `RevisionRequestId` (NULL **UK** FK → `RevisionRequests`). `UK (AssignmentId, StudentId, AttemptNo)`, `UK (StudentId, ClientRequestId)`.
10. **`SubmissionFiles`** — `SubmissionFileId` (PK), `SubmissionId` (FK), `OriginalName`, `StorageKey` (UK), `SizeBytes` (`> 0`), `Sha256` (`CHAR(64)`), `CreatedAt`.
11. **`Grades`** — `GradeId` (PK), `SubmissionId` (FK UK), `Score` (`DECIMAL(4,2)`, `CHECK 0..10`), `Feedback`, `Status` (`DRAFT`/`PUBLISHED`), `UpdatedAt`, `PublishedAt`.
12. **`Notifications`** — `NotificationId` (PK), `ClassId` (NULL FK), `AssignmentId` (NULL FK), `Type`, `Title`, `Message`, `CreatedAt`. `CHECK` ràng buộc `CLASS_NOTICE` ↔ `ClassId` và 4 loại còn lại ↔ `AssignmentId`.
13. **`NotificationRecipients`** — PK ghép (`NotificationId`, `UserId`), `ReadAt` (NULL).
14. **`AuditLogs`** — `LogId` (PK), `ActorId` (NULL FK), `Action`, `TargetType`, `TargetId`, `IpAddress`, `Description`, `CreatedAt`.

- **Chỉ mục nóng:** `Classes(TeacherId, Status)`, `Classes(SubjectId)`, `ClassMembers(StudentId, Status)`, `Assignments(ClassId, Status, DueAt)`, `RevisionRequests(AssignmentId, StudentId, DueAt)`, `Submissions(AssignmentId, StudentId, AttemptNo)` *(UK)*, `Notifications(ClassId, CreatedAt DESC)`, `Notifications(AssignmentId, CreatedAt DESC)`, `NotificationRecipients(UserId, ReadAt, NotificationId)`, `AuditLogs(CreatedAt DESC)`, `AuditLogs(ActorId, CreatedAt DESC)`.
- **Phân quyền MySQL (`scripts/setup-db.sql`):** `migration_admin` (Flyway + `mysqldump`); `app_user` (chỉ `SELECT/INSERT` trên `AuditLogs`, không có `UPDATE/DELETE`).

---

## 8. Lập trình mạng, Xử lý tệp & Bảo mật LAN

### 8.1. Thiết kế tầng Socket & Cơ chế giao thức
- **UDP Discovery Responder (`UDP 8081`) — `java.net.DatagramSocket`:**
  - Chạy trên thread nền nhẹ trong Spring Boot; lắng nghe `0.0.0.0:8081` với buffer `512 byte`.
  - Nhận đúng magic string `DISCOVER_ASSIGNMENT_LAN` → phản hồi unicast JSON `{ "host": "<LAN-IP>", "port": 8080, "app": "assignment-lan", "version": "1.0" }`.
  - Xử lý **lặp/mất gói UDP** ở phía client (`NetworkProbeCli`): đặt `SO_TIMEOUT = 1000ms`, gửi broadcast `255.255.255.255` (hoặc subnet broadcast `192.168.1.255`), retry tối đa 3 lần kèm backoff.
- **Công cụ kiểm chứng giao thức `tools/net-probe` (`NetworkProbeCli` — Java thuần):**
  - Chạy độc lập từ bất kỳ máy khách Windows/macOS nào để tự động kiểm chứng & in số liệu đo lường:
    1. **UDP Discovery (`:8081`):** đo độ trễ tìm máy chủ (ms) và tỷ lệ phản hồi.
    2. **TCP Connect (`:8080` & `:3306`):** đo thời gian thiết lập kết nối TCP (`Socket.connect`), xác nhận `8080` mở và **`3306` từ chối kết nối**.
    3. **HTTP/1.1 Protocol Suite:** xác nhận `Connection: keep-alive` (so sánh 10 req cùng conn vs mở conn mới), `ETag`/`If-None-Match` trả `304`, `Range: bytes=0-1023` trả `206`, và export ZIP trả `Transfer-Encoding: chunked`.
    4. **Clock Sync (`GET /api/v1/time`):** đo `RTT` và độ lệch `offset = serverTime - (t0 + RTT/2)`.
- **Idempotency tầng Ứng dụng vs độ tin cậy TCP (*End-to-End Argument*):**
  - TCP đảm bảo byte đến đúng thứ tự trong 1 phiên; nhưng nếu kết nối đứt đúng lúc server đã commit mà client chưa nhận HTTP `201`, client retry trên **phiên TCP mới** → `ClientRequestId` chống tạo bản nộp trùng.

### 8.2. Quy trình tiếp nhận nộp bài (6 bước tách pha I/O mạng khỏi DB)
1. **Pre-check nhanh (không mở transaction):** Xác thực session, `ClassMembers.Status = ACTIVE`, bài `PUBLISHED`, `IsLocked = false`, xét hạn nộp (`RevisionRequests` → `LateUntil ?? DueAt`), đĩa `data/storage` trống ≥ 5 GB, pre-check `ClientRequestId` (trùng cùng bài → trả kết quả cũ; khác bài → `409`).
2. **Stream ghi `data/tmp` (không giữ DB connection):** Ghi 1–5 tệp (tổng ≤ 50 MiB) qua buffer `64 KiB` + `DigestOutputStream` (**vừa ghi vừa đếm byte vừa tính SHA-256 trong 1 lượt**).
3. **Kiểm tra nội dung thật:** Đuôi tệp thuộc whitelist; **Apache Tika kèm `Metadata(TikaCoreProperties.RESOURCE_NAME_KEY)`** phân biệt đúng `.docx/.xlsx/.pptx` với `.zip`. **Không tự giải nén tệp.**
4. **Transaction ngắn:** Re-check `ClientRequestId`, khóa dòng `ClassMembers(ClassId, StudentId)` bằng `SELECT ... FOR UPDATE`, tính `AttemptNo`, lưu `Submissions` (gắn `RevisionRequestId` nếu có) & `SubmissionFiles`.
5. **Di chuyển nguyên tử:** `Files.move(..., ATOMIC_MOVE)` sang `data/storage` (O(1) cùng ổ đĩa) trước khi commit; lỗi DB thì xóa tệp mới vừa chuyển. Job dọn rác chỉ xóa tệp trong `data/tmp` **cũ hơn 2 giờ**.
6. **Hoàn tất:** Ghi `AuditLogs` (`SUBMIT`) và trả kết quả kèm `AttemptNo`, `Sha256`, `serverTime`.

### 8.3. Bảo mật tối giản & đúng thực tế LAN
- **BCrypt (cost 10)**, khóa 5 phút sau 5 lần sai + rate-limit login in-memory.
- Session cookie `HttpOnly`, `SameSite=Lax`, bảo vệ CSRF (`X-XSRF-TOKEN`); không bật `Secure` trên HTTP LAN.
- Lưu tệp ngoài thư mục tĩnh bằng `StorageKey` ngẫu nhiên; header bảo mật (`X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Content-Security-Policy` offline).
- **Hạn chế bảo mật & hướng nâng cấp:** Giao tiếp HTTP plaintext có nguy cơ lộ thông tin nếu mạng bị nghe lén → hướng mở rộng thực tế là bổ sung **HTTPS/TLS nội bộ** (chứng chỉ CA tự ký, TLS handshake) và **HTTP/2** (multiplexing tránh Head-of-Line blocking).

---

## 9. Lộ trình triển khai, Kiểm thử & Demo trên LAN

### 6 giai đoạn thực hiện
| Giai đoạn | Công việc chính | Kết quả bàn giao |
| :--- | :--- | :--- |
| **GĐ 1: Hạ tầng, CSDL & Socket nền** | Monorepo Spring Boot + React, `setup-db.sql`, Flyway V1..V4 (14 bảng, `utf8mb4_0900_as_ci`), **`UdpDiscoveryResponder` (`:8081`)**, `build`/`start` (`.ps1`/`.sh`) | Chạy local cả Windows & macOS, `3306` chỉ bind `127.0.0.1` |
| **GĐ 2: Xác thực & Quản trị** | `HttpSession` + BCrypt + CSRF + khóa 5 lần sai, `Users`, `Subjects` (chuẩn hóa & gộp), `AuditLogs`, `GET /time` | Phân quyền đúng 3 vai trò, hủy session tức thì |
| **GĐ 3: Lớp học & Bài tập** | `JoinCode`, `ACTIVE`/`REMOVED`, CRUD/publish/lock-unlock/archive, tệp đề hỗ trợ **`ETag`/`304` & `Range`/`206`** | GV giao bài kèm tệp đề, SV tải/cache đúng giao thức |
| **GĐ 4: Nộp bài & Chịu lỗi mạng** | Stream 1–5 tệp + SHA-256 1 lượt + Tika `Metadata` + `ClientRequestId` + khóa `ClassMembers` + `RevisionRequests` | Nộp/nộp lại nhanh, chịu lỗi retry/đứt mạng |
| **GĐ 5: Chấm điểm, Export & Thông báo** | `Grades` nháp/công bố, CSV stream (chống injection), ZIP stream **`chunked` (`BEST_SPEED`)**, `Notifications` cho SV | Hoàn thiện trọn luồng & `/admin/system` |
| **GĐ 6: `NetworkProbeCli`, Tải k6 & LAN** | Viết **`tools/net-probe`**, test JUnit/Vitest/Playwright, k6 (2 kịch bản), đo **LAN 1 Gbps vs Wi-Fi**, `backup`/`restore` | Đạt 100% `TC01–TC18`, đầy đủ bảng số liệu báo cáo |

### Các ca kiểm thử bắt buộc (`TC01–TC18`)
| Mã | Kịch bản kiểm thử | Kết quả mong đợi |
| :--- | :--- | :--- |
| **TC01** | Đăng nhập đúng 3 vai trò (`ADMIN`, `TEACHER`, `STUDENT`) | Vào đúng màn hình; `MustChangePassword` ép đổi mật khẩu |
| **TC02** | Đăng nhập sai mật khẩu 5 lần liên tiếp | Khóa tạm 5 phút, hiện thời điểm mở khóa |
| **TC03** | GV thêm môn mới; ADMIN gộp 2 môn trùng & thử `"Toán"` vs `"Toan"` | Phân biệt đúng dấu tiếng Việt; gộp môn không mất lớp |
| **TC04** | GV tạo bài kèm nhiều tệp đề, công bố bài | SV `ACTIVE` thấy bài, tải tệp đề & nhận `ASSIGNMENT_PUBLISHED` |
| **TC05** | SV nộp 3 tệp hợp lệ đúng hạn (tổng ≤ 50 MiB) | Lưu `AttemptNo = 1`, `DueAtSnapshot`, trả `Sha256` |
| **TC06** | Retry cùng `ClientRequestId` (cùng và khác `AssignmentId`) | Cùng bài → trả kết quả cũ; khác bài → `409 Conflict` |
| **TC07** | Nộp quá hạn / `IsLocked` / > 50 MiB / `.exe` đổi đuôi `.pdf` | Từ chối đúng mã lỗi, không để lại tệp rác |
| **TC08** | GV tạo `RevisionRequest` (cả SV đã nộp & chưa nộp quá hạn) | SV nhận `REVISION_REQUESTED`, nộp được khi `now <= DueAt` |
| **TC09** | SV A truy cập danh sách hoặc tải bài nộp của SV B | Chỉ thấy bài mình / trả `403 Forbidden`, ghi `ACCESS_DENIED` |
| **TC10** | GV chấm `DRAFT`, sau đó `PUBLISHED` | SV không thấy `DRAFT`; thấy ngay & nhận `GRADE_PUBLISHED` khi công bố |
| **TC11** | Xuất CSV & ZIP (có tệp trùng tên, ký tự `=`, `\t`) | CSV mở Excel không lỗi tiếng Việt/công thức; ZIP đủ tệp, `chunked` |
| **TC12** | 2 request nộp đồng thời từ 1 SV; ngắt kết nối giữa chừng | Chỉ tạo 1 bản nộp hợp lệ; tệp tạm > 2 giờ được dọn sạch |
| **TC13** | Test tải k6 qua LAN: (a) 40 VU duyệt & nộp 2–5 MiB, (b) 10–40 VU nộp 20–50 MiB | Danh sách `p95 < 300 ms`, 0 lỗi DB pool/OOM, không mất tệp |
| **TC14** | Loại SV (`REMOVED`) hoặc lưu trữ lớp (`ARCHIVED`) rồi cố nộp | Chặn nộp mới, vẫn giữ lịch sử bài đã nộp |
| **TC15** | Chạy `backup` rồi diễn tập `restore` (`.ps1`/`.sh`) vào DB/thư mục thử | Dữ liệu & checksum SHA-256 tệp khôi phục khớp 100% |
| **TC16** | `NetworkProbeCli` / `curl -i` kiểm tra Keep-Alive, `ETag`, `Range`, ZIP | Chung conn TCP; tải lại trả `304`; `Range` trả `206`; ZIP dùng `chunked` |
| **TC17** | `NetworkProbeCli` gửi `UDP 8081` broadcast & kiểm tra cổng `8080`/`3306` | Discovery trả đúng `192.168.1.10:8080`; **`8080` mở, `3306` bị chặn** |
| **TC18** | Benchmark **Ethernet 1 Gbps vs Wi-Fi** (upload 50 MiB, `RTT/2` sync) | Ghi đủ bảng Throughput, TCP connect RTT, API `p50/p95/p99` & clock offset |

### Chuẩn bị triển khai LAN & demo (Windows & macOS)
- **Máy chủ local:** Cài **JDK 25 LTS** & MySQL 8.0 (`bind-address = 127.0.0.1`), đặt IP tĩnh (`192.168.1.10`), tắt Sleep.
  - **Windows:** Mở Inbound **TCP `8080` & UDP `8081` (Private)** trên Windows Firewall (giữ **`3306` đóng**); chạy `scripts/build.ps1` → `scripts/start.ps1`; sao lưu/khôi phục bằng `backup.ps1` / `restore.ps1`.
  - **macOS:** Cho phép Java/Terminal trong *System Settings → Network → Firewall* (giữ **`3306` đóng**); chạy `./scripts/build.sh` → `./scripts/start.sh`; sao lưu/khôi phục bằng `backup.sh` / `restore.sh`.
- **Thiết bị mạng:** Router Wi-Fi riêng (tắt AP Isolation nếu có) + switch/cáp LAN 1 Gbps để đối chiếu tốc độ, tối thiểu 3 máy khách.
- **Kiểm chứng CLI đa nền tảng:**
  - **Windows:** `ipconfig`, `arp -a`, `ping 192.168.1.10`, `Test-NetConnection 192.168.1.10 -Port 8080` (và xác nhận `-Port 3306` thất bại), chạy `NetworkProbeCli` & `curl -i`.
  - **macOS:** `ipconfig getifaddr en0`, `arp -a`, `ping 192.168.1.10`, `nc -zv 192.168.1.10 8080` (và xác nhận `3306` thất bại), chạy `NetworkProbeCli` & `curl -i`.

### Hạn chế mạng & Hướng mở rộng
- **HTTP plaintext → HTTPS/TLS nội bộ:** Cấp chứng chỉ CA nội bộ (TLS handshake) để bảo vệ mật khẩu và cookie trên đường truyền.
- **HTTP/1.1 → HTTP/2:** Multiplexing nhiều luồng trên 1 kết nối TCP, giảm Head-of-Line blocking tầng ứng dụng.
- **IPv4 → Dual-stack IPv6:** Mở rộng không gian địa chỉ và Neighbor Discovery (NDP) thay cho ARP.
