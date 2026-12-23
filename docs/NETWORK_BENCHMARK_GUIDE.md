# Hướng Dẫn Kiểm Chứng Giao Thức Mạng & Đo Tải Thực Nghiệm LAN (`TC13`, `TC16`, `TC17`, `TC18`)

Tài liệu này cung cấp quy trình từng bước trên **Windows (PowerShell)** và **macOS (Terminal / zsh)** để kiểm chứng toàn bộ tầng Socket UDP/TCP, giao thức HTTP/1.1 (`Keep-Alive`, `ETag`/`304`, `Range`/`206`, `Transfer-Encoding: chunked`, đồng bộ giờ `RTT/2`) và đo tải thực nghiệm **Ethernet 1 Gbps vs Wi-Fi** cho báo cáo đồ án Lập trình Mạng máy tính.

---

## 1. Chuẩn bị Hạ tầng Mạng LAN (`192.168.1.0/24`)

### 1.1. Cấu hình Máy chủ (`192.168.1.10`)
- **MySQL 8.0:** Giữ `bind-address = 127.0.0.1` (cổng `3306` chỉ lắng nghe loopback nội bộ).
- **Spring Boot JAR (JDK 25 LTS):** Lắng nghe `0.0.0.0:8080` (TCP/HTTP/1.1) và `0.0.0.0:8081` (UDP Broadcast Discovery), chạy với `-Xms512m -Xmx1g -XX:+UseG1GC`.
- **Router / Switch:** Tắt **AP Isolation (Client Isolation)** trên Router Wi-Fi để các máy khách trong cùng broadcast domain `/24` trao đổi được gói ARP và UDP Broadcast với `192.168.1.10`.

### 1.2. Mở Tường lửa Tối thiểu (*Least Exposure*) & Kiểm tra Tầng 1–3

**Trên Windows (PowerShell Administrator tại máy chủ `192.168.1.10`):**
```powershell
New-NetFirewallRule -DisplayName "AssignmentLAN-HTTP-8080" -Direction Inbound -Profile Private -Protocol TCP -LocalPort 8080 -Action Allow
New-NetFirewallRule -DisplayName "AssignmentLAN-UDP-8081"  -Direction Inbound -Profile Private -Protocol UDP -LocalPort 8081 -Action Allow
```

**Kiểm tra thông mạch Tầng 1–3 từ máy khách Windows:**
```powershell
ipconfig
ping -n 4 192.168.1.10
arp -a | findstr 192.168.1.10
Test-NetConnection 192.168.1.10 -Port 8080   # Mong doi: TcpTestSucceeded : True
Test-NetConnection 192.168.1.10 -Port 3306   # Mong doi: TcpTestSucceeded : False (MySQL co lap!)
```

**Kiểm tra thông mạch Tầng 1–3 từ máy khách macOS:**
```zsh
ipconfig getifaddr en0
ping -c 4 192.168.1.10
arp -a | grep 192.168.1.10
nc -zv -G 2 192.168.1.10 8080                # Mong doi: Connection to 192.168.1.10 port 8080 [tcp/*] succeeded!
nc -zv -G 2 192.168.1.10 3306                # Mong doi: Connection refused / timed out (MySQL co lap!)
```

---

## 2. Kiểm chứng Socket & Giao thức HTTP/1.1 bằng `NetworkProbeCli` (`TC16` & `TC17`)

`tools/net-probe/NetworkProbeCli.java` là công cụ Java 25 thuần (`java.net.DatagramSocket`, `java.net.Socket`, `java.net.http.HttpClient`), không phụ thuộc thư viện ngoài, chạy giống hệt nhau trên Windows và macOS.

### 2.1. Biên dịch `NetworkProbeCli` (Windows & macOS)
```bash
javac --release 25 -Xlint:all tools/net-probe/NetworkProbeCli.java
```

### 2.2. Chạy `TC17` — UDP Broadcast Discovery (`:8081`), TCP Handshake RTT (`:8080`) & Cô lập `:3306`
Gửi gói `DISCOVER_ASSIGNMENT_LAN` tới cả `255.255.255.255` và địa chỉ subnet broadcast (ví dụ `192.168.1.255`) với `SO_TIMEOUT = 1000ms` + 3 lần retry (`200ms`, `400ms`, `800ms`), đo RTT bắt tay TCP 3 bước, đồng bộ giờ `offset = serverTime - (t0 + RTT/2)` và so sánh 10 request `HTTP/1.1 Keep-Alive` vs 10 kết nối TCP mới (`Connection: close`):

**Windows (PowerShell) & macOS (zsh):**
```bash
java -cp tools/net-probe NetworkProbeCli 192.168.1.10 8080 8081
```

### 2.3. Chạy `TC16` — Tự động Đăng nhập + Kiểm chứng `ETag`/`304`, `Range`/`206` & ZIP `chunked`
Chế độ `--auto-auth` tự động lấy `XSRF-TOKEN` từ `/api/v1/time`, đăng nhập tài khoản giảng viên mẫu (`gv.nguyen` / `Demo@123`) nhận `LANSUBMIT_SESSION`, tự động phát hiện (hoặc tạo tạm rồi dọn sạch) tệp kiểm thử để xác minh:
1. `GET` lần 1 → `200 OK` + đọc `ETag: "<sha256>"` & `Accept-Ranges: bytes` + `Content-Disposition` chuẩn RFC 5987.
2. `GET` lần 2 kèm `If-None-Match: "<sha256>"` → **`304 Not Modified` (0 byte payload)**.
3. `GET` lần 3 kèm `Range: bytes=0-63` → **`206 Partial Content`** + `Content-Range: bytes 0-63/...` khớp từng byte.
4. `GET /api/v1/assignments/{id}/export?type=files` trên **raw TCP `Socket` HTTP/1.1** → xác nhận header **`Transfer-Encoding: chunked`**, giải mã từng khung hex chunk RFC 9112 và kiểm tra chữ ký ZIP `PK`.

**Windows (PowerShell):**
```powershell
java -cp tools/net-probe NetworkProbeCli 192.168.1.10 8080 8081 `
  --auto-auth --strict --json-out=data/net-probe-tc16.json
```

**macOS (zsh):**
```zsh
java -cp tools/net-probe NetworkProbeCli 192.168.1.10 8080 8081 \
  --auto-auth --strict --json-out=data/net-probe-tc16.json
```
*(Khi mọi kiểm tra đạt `PASS`, tiến trình in bảng tổng hợp ASCII, xuất file JSON và trả về mã thoát `0`.)*

### 2.4. Đối chiếu Thủ công bằng `curl -i` (Tùy chọn cho Slide Demo `TC16`)
> Lưu ý trên Windows PowerShell: gõ `curl.exe` thay vì `curl` (để không gọi alias `Invoke-WebRequest`).

```bash
# 1. Dang nhap luu cookie LANSUBMIT_SESSION & XSRF-TOKEN
curl.exe -i -c cookies.txt -H "Content-Type: application/json" \
  -d "{\"username\":\"gv.nguyen\",\"password\":\"Demo@123\"}" \
  http://192.168.1.10:8080/api/v1/auth/login

# 2. Tai tep lan 1 -> HTTP/1.1 200 OK (ghi lai gia tri ETag: "<sha256>")
curl.exe -i -b cookies.txt http://192.168.1.10:8080/api/v1/assignment-files/1/download -o nul

# 3. Tai lai kem If-None-Match -> HTTP/1.1 304 Not Modified (0 byte body)
curl.exe -i -b cookies.txt -H "If-None-Match: \"<sha256>\"" \
  http://192.168.1.10:8080/api/v1/assignment-files/1/download

# 4. Tai mot phan kem Range -> HTTP/1.1 206 Partial Content (Content-Range: bytes 0-63/...)
curl.exe -i -b cookies.txt -H "Range: bytes=0-63" \
  http://192.168.1.10:8080/api/v1/assignment-files/1/download

# 5. Stream ZIP ca lop -> HTTP/1.1 200 OK + Transfer-Encoding: chunked
curl.exe -i -b cookies.txt "http://192.168.1.10:8080/api/v1/assignments/1/export?type=files" -o class.zip
```

---

## 3. Đo Tải Đồng Thời Mạng LAN với k6 (`TC13`)

Cài đặt `k6` trên máy khách đo tải:
- **Windows:** `winget install GrafanaLabs.k6`
- **macOS:** `brew install k6`

> **Lưu ý cơ chế chống brute-force (`LoginRateLimiter`):** Máy chủ giới hạn `20 lần đăng nhập/phút/IP`. Khi chạy 40 VU từ **1 máy khách LAN duy nhất**, pha `setup()` của `scripts/k6-lan-benchmark.js` tự động đăng nhập theo đợt 20 tài khoản sinh viên thực tế trong danh sách lớp (`Username = Password = MSSV`), đợi cửa sổ trượt 61 giây rồi đăng nhập đợt tiếp theo trước khi bắt đầu phát tải chính thức (trên `127.0.0.1` quá trình này diễn ra tức thì `< 1s`).

### 3.1. Kịch bản A (`TC13a`) — 40 Sinh viên Duyệt lớp & Nộp tệp 2–5 MiB Đồng thời
Kiểm chứng ngưỡng bắt buộc `list_api_duration_ms p(95) < 300 ms`, tỷ lệ nộp thành công `> 99%`, CSRF `X-XSRF-TOKEN` hợp lệ và sinh UUIDv4 `clientRequestId` chống nộp trùng:

**Windows (PowerShell):**
```powershell
k6 run -e SCENARIO=A -e BASE_URL=http://192.168.1.10:8080 -e VUS=40 `
  -e NETWORK_LABEL="LAN-40VU-Mix" -e SUMMARY_JSON=data/k6-tc13a.json `
  scripts/k6-lan-benchmark.js
```

**macOS (zsh):**
```zsh
k6 run -e SCENARIO=A -e BASE_URL=http://192.168.1.10:8080 -e VUS=40 \
  -e NETWORK_LABEL="LAN-40VU-Mix" -e SUMMARY_JSON=data/k6-tc13a.json \
  scripts/k6-lan-benchmark.js
```

### 3.2. Kịch bản B (`TC13b`) — 10–40 VU Upload Tệp Nặng 20–50 MiB (Kiểm chứng Không Nghẽn RAM/DB Pool)
Kiểm chứng cơ chế tách pha I/O mạng khỏi HikariCP (`spring.jpa.open-in-view=false`, buffer `64 KiB`, `file-size-threshold=1MB`):

```bash
k6 run -e SCENARIO=B -e BASE_URL=http://192.168.1.10:8080 \
  -e HEAVY_VUS=20 -e HEAVY_ITERS=2 -e HEAVY_FILE_MB=30 \
  -e NETWORK_LABEL="LAN-Heavy-30MiB" -e SUMMARY_JSON=data/k6-tc13b.json \
  scripts/k6-lan-benchmark.js
```

---

## 4. Thực Nghiệm So Sánh Ethernet 1 Gbps vs Wi-Fi (`TC18`)

### 4.1. Quy trình Đo Đối chứng Có Kiểm soát
Sử dụng cùng 1 máy chủ (`192.168.1.10` nối cáp Gigabit vào Switch/Router) và cùng 1 máy khách đo tải:

1. **Lượt 1 — Cáp Ethernet 1 Gbps (IEEE 802.3ab Full-Duplex):**
   - Cắm cáp LAN Cat5e/Cat6 vào máy khách, **tắt Wi-Fi** trên máy khách để đảm bảo 100% lưu lượng đi qua card Ethernet.
   - Chạy `NetworkProbeCli` và `k6` (upload 50 MiB x 10 VU):
     ```bash
     java -cp tools/net-probe NetworkProbeCli 192.168.1.10 8080 8081 --auto-auth --json-out=data/probe-ethernet.json

     k6 run -e SCENARIO=B -e BASE_URL=http://192.168.1.10:8080 \
       -e HEAVY_VUS=10 -e HEAVY_ITERS=2 -e HEAVY_FILE_MB=50 \
       -e NETWORK_LABEL="Ethernet-1Gbps" -e SUMMARY_JSON=data/k6-ethernet-50mb.json \
       scripts/k6-lan-benchmark.js
     ```

2. **Lượt 2 — Mạng Không dây Wi-Fi (IEEE 802.11ac/ax Half-Duplex CSMA/CA):**
   - Rút cáp LAN khỏi máy khách, bật **Wi-Fi** kết nối cùng subnet `192.168.1.0/24`.
   - Chạy lại đúng bộ lệnh trên với nhãn `Wi-Fi`:
     ```bash
     java -cp tools/net-probe NetworkProbeCli 192.168.1.10 8080 8081 --auto-auth --json-out=data/probe-wifi.json

     k6 run -e SCENARIO=B -e BASE_URL=http://192.168.1.10:8080 \
       -e HEAVY_VUS=10 -e HEAVY_ITERS=2 -e HEAVY_FILE_MB=50 \
       -e NETWORK_LABEL="Wi-Fi-802.11" -e SUMMARY_JSON=data/k6-wifi-50mb.json \
       scripts/k6-lan-benchmark.js
     ```

---

## 5. Mẫu Bảng Ghi Nhận Số Liệu Báo Cáo (`TC16`, `TC17`, `TC18`)

### Bảng 5.1. Số liệu Đo Giao thức tầng Socket & HTTP/1.1 (`NetworkProbeCli`)
| Chỉ số đo lường | Ethernet 1 Gbps | Wi-Fi (802.11ac/ax) | Kỳ vọng / Đánh giá giao thức |
| :--- | :---: | :---: | :--- |
| **UDP Discovery `:8081` Latency** | `... ms` | `... ms` | `< 20 ms`, nhận đúng JSON `192.168.1.10:8080` |
| **TCP 3-Way Handshake RTT (`:8080`)** | `... ms` | `... ms` | Ethernet ổn định `< 2 ms`; Wi-Fi dao động cao hơn |
| **Cô lập cổng MySQL (`:3306`)** | `CLOSED/REFUSED` | `CLOSED/REFUSED` | Bắt buộc bị từ chối từ mọi máy khách LAN |
| **SNTP Clock Sync (`RTT` / `offset`)** | `... ms / ... ms` | `... ms / ... ms` | `offset = serverTime - (t0 + RTT/2)` chính xác tới ms |
| **10 req `HTTP/1.1 Keep-Alive` (tổng / TB)** | `... ms (... ms/req)` | `... ms (... ms/req)` | Tái sử dụng 1 kết nối TCP, bỏ 9 lần bắt tay `SYN` |
| **10 req `Connection: close` (tổng / TB)** | `... ms (... ms/req)` | `... ms (... ms/req)` | Tốn 10 lần bắt tay 3 bước TCP + đóng `FIN` |
| **Hệ số tăng tốc Keep-Alive (`New / KA`)** | `... x` | `... x` | Hiệu quả rõ rệt hơn trên Wi-Fi có RTT cao |
| **Cache `ETag` / `If-None-Match` → `304`** | `PASS (0 B)` | `PASS (0 B)` | Tiết kiệm 100% băng thông tải lại tệp không đổi |
| **Tải từng phần `Range: bytes=0-63` → `206`** | `PASS (64 B)` | `PASS (64 B)` | Cho phép nối tiếp tải tệp lớn khi rớt Wi-Fi |
| **Stream ZIP `Transfer-Encoding: chunked`** | `PASS (... chunks)` | `PASS (... chunks)` | Stream trực tiếp `Deflater.BEST_SPEED`, không nhồi RAM |

### Bảng 5.2. Số liệu Đo Tải & Băng thông Ứng dụng (`scripts/k6-lan-benchmark.js`)
*(Sao chép trực tiếp dòng `Markdown Row` được in ở cuối mỗi lần chạy `k6` vào bảng dưới đây)*

| Môi trường mạng | Kịch bản | Clock RTT TB | Clock Offset TB | List API `p50 / p95 / p99` | Upload `p50 / p95` | Goodput Tổng (`MiB/s` & `Mbps`) | Tỷ lệ lỗi HTTP |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **Ethernet-1Gbps** | `A (40 VU, 2-5 MiB)` | `... ms` | `... ms` | `... / ... / ... ms` | `... / ... ms` | `... MiB/s (... Mbps)` | `0.00%` |
| **Wi-Fi-802.11** | `A (40 VU, 2-5 MiB)` | `... ms` | `... ms` | `... / ... / ... ms` | `... / ... ms` | `... MiB/s (... Mbps)` | `0.00%` |
| **Ethernet-1Gbps** | `B (10 VU, 50 MiB)` | `... ms` | `... ms` | `... / ... / ... ms` | `... / ... ms` | `... MiB/s (... Mbps)` | `0.00%` |
| **Wi-Fi-802.11** | `B (10 VU, 50 MiB)` | `... ms` | `... ms` | `... / ... / ... ms` | `... / ... ms` | `... MiB/s (... Mbps)` | `0.00%` |

### Gợi ý Nhận xét Chuyên môn Mạng cho Báo cáo
1. **Ethernet Full-Duplex vs Wi-Fi Half-Duplex (CSMA/CA):** Cáp Ethernet 1 Gbps truyền/nhận song công trên cặp dây riêng qua Switch nên gần như không có va chạm gói, đạt thông lượng ứng dụng (HTTP goodput) tiệm cận giới hạn vật lý (~800–940 Mbps sau khi trừ header Ethernet/IPv4/TCP/HTTP multipart). Ngược lại, Wi-Fi chia sẻ môi trường vô tuyến bán song công và phải chờ `DIFS/SIFS + Random Backoff` (CSMA/CA) cùng gói `802.11 ACK`, khiến jitter (`p95`/`p99`) tăng mạnh khi 10–40 máy khách cùng phát.
2. **Hiệu quả của `HTTP/1.1 Keep-Alive`:** Khi RTT mạng không dây tăng, việc giữ kết nối TCP bền vững (`keep-alive-timeout: 60s`, `max-keep-alive-requests: 200`) giúp loại bỏ hoàn toàn độ trễ `1 RTT` của bắt tay TCP 3 bước (`SYN` → `SYN-ACK` → `ACK`) và hiện tượng *TCP Slow Start* ở các request kế tiếp.
3. **Tách pha I/O mạng khỏi DB Connection Pool:** Nhờ `spring.jpa.open-in-view: false`, Virtual Threads (JDK 25) và ghi luồng `64 KiB` ra `data/tmp` trước khi mở giao dịch ngắn trên MySQL, các API đọc danh sách vẫn giữ `p95 < 300 ms` ngay cả khi nhiều luồng đang upload tệp 50 MiB qua Wi-Fi chậm.
