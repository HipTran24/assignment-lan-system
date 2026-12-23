# API Contract (MVP — `/api/v1`)

> Dùng làm **hợp đồng chung** để Hiệp (BE), An (DB), Tiên (FE) và Bảo (FE/BE nhẹ) làm việc **song song độc lập** (không chờ đợi nhau).  
> Mọi lỗi trả chuẩn **RFC 7807 `ProblemDetail`** kèm `code` và `timestamp`.  
> Xác thực bằng **Session Cookie `LANSUBMIT_SESSION`** (`HttpOnly`, `SameSite=Lax`, **không `Secure`** trên HTTP LAN) + header **`X-XSRF-TOKEN`** cho request thay đổi dữ liệu.

---

## 1. Hệ thống & Đồng bộ giờ

### `GET /api/v1/time` *(Public — Bảo `B1-4` / đã có bản chạy sẵn)*
```json
{
  "serverTime": "2026-12-21T08:15:24.123Z",
  "epochMs": 1797840924123
}
```
Client tính: `RTT = t1 - t0`, `offsetMs = epochMs - (t0 + RTT/2)`.

### `GET /api/v1/admin/system` *(`ADMIN` — Bảo `B1-4`)*
```json
{
  "lanIp": "192.168.1.10",
  "httpPort": 8080,
  "discoveryUdpPort": 8081,
  "dbPortExposedToLan": false,
  "usableDiskBytes": 85899345920,
  "uptimeSeconds": 4320,
  "serverTime": "2026-12-21T08:15:24.123Z"
}
```

---

## 2. Xác thực (`Hiệp H1-4`)

### `POST /api/v1/auth/login` *(Public)*
Request:
```json
{ "username": "2380600636", "password": "..." }
```
Response `200 OK`:
```json
{
  "userId": 11,
  "username": "2380600636",
  "fullName": "Trần Thanh Hiệp",
  "role": "STUDENT",
  "studentCode": "2380600636",
  "email": null
}
```
Lỗi `423 Locked` khi sai mật khẩu 5 lần liên tiếp (khóa 5 phút).

### `POST /api/v1/auth/logout` *(Authenticated)* → `204 No Content`
### `GET /api/v1/auth/me` *(Authenticated)* → `UserDto` (như trên)
### `POST /api/v1/auth/change-password` *(Authenticated)*
Request: `{ "currentPassword": "...", "newPassword": "..." }` → `200 OK` (`UserDto`, tự động vô hiệu hóa các phiên đăng nhập song song khác).

---

## 3. Danh mục môn học & Audit Logs (`An A2-4`)

### `GET /api/v1/subjects` *(`ADMIN`, `TEACHER`)*
```json
[{ "subjectId": 1, "subjectName": "Lập trình Mạng máy tính" }]
```

### `GET /api/v1/admin/users` *(`ADMIN`)* → danh sách tài khoản (`userId`, `username`, `fullName`, `role`, `studentCode`, `email`, `active`, `locked`)
### `POST /api/v1/admin/users` *(`ADMIN`)* → `201 Created` (tạo lẻ Giảng viên hoặc Sinh viên)
### `POST /api/v1/admin/users/import-students` *(`ADMIN`)* → nhập danh sách sinh viên hàng loạt từ văn bản Excel/CSV (`Username = Password = MSSV`) kèm tùy chọn gắn lớp
### `POST /api/v1/admin/users/import-students-file` *(`ADMIN`, `multipart/form-data`)* → tải lên trực tiếp tệp **`.xlsx`**, `.csv`, `.tsv` hoặc `.txt` kèm `classId` tùy chọn
### `PATCH /api/v1/admin/users/{userId}/status` *(`ADMIN`)* → khóa / mở khóa tài khoản (tự động hủy phiên đang mở)
### `POST /api/v1/admin/users/{userId}/reset-password` *(`ADMIN`)* → đặt lại mật khẩu tài khoản

### `GET /api/v1/admin/logs?page=0&size=20&action=&from=&to=` *(`ADMIN`)*
```json
{
  "content": [
    {
      "logId": 1,
      "actorId": 3,
      "action": "SUBMIT",
      "targetType": "SUBMISSION",
      "targetId": 1002,
      "ipAddress": "192.168.1.42",
      "description": "AttemptNo=2, files=2",
      "createdAt": "2026-12-21T08:15:24.000Z"
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

---

## 4. Lớp học & Thành viên (`Bảo B2-3`, `Tiên T2-4`)

### `GET /api/v1/classes` *(`TEACHER`, `STUDENT`, `ADMIN`)*
```json
[
  {
    "classId": 10,
    "className": "Lập trình Mạng máy tính - N01",
    "subjectName": "Lập trình Mạng máy tính",
    "teacherName": "ThS. Nguyễn Minh Quang",
    "joinCode": "NET2026A",
    "status": "ACTIVE",
    "memberCount": 42
  }
]
```

### `POST /api/v1/classes` *(`TEACHER` — Bảo `B2-3`)* → `201 Created` (`ClassSummaryDto`)
### `PATCH /api/v1/classes/{classId}/archive` *(`TEACHER` sở hữu lớp, `ADMIN`)* → `200 OK` (`ClassSummaryDto`)
### `POST /api/v1/classes/join` *(`STUDENT` — Bảo `B2-3`)*
Request: `{ "joinCode": "NET2026A" }` → `200 OK` (`ClassSummaryDto`)

### `GET /api/v1/classes/{classId}/members` *(`TEACHER` sở hữu lớp, `ADMIN` — Tiên `T2-4`)*
### `DELETE /api/v1/classes/{classId}/members/{studentId}` *(`TEACHER` sở hữu lớp — Bảo `B2-3`)* → `204 No Content` (chuyển `REMOVED`, giữ nguyên bài nộp cũ).

---

## 5. Bài tập & Tệp đề (`Hiệp H2-1`)

- `GET /api/v1/classes/{classId}/assignments`
- `POST /api/v1/classes/{classId}/assignments` *(`TEACHER`)*
- `GET /api/v1/assignments/{assignmentId}` → trả `AssignmentDetailDto` (xem `src/mocks/seedData.ts`)
- `PUT /api/v1/assignments/{assignmentId}` *(`TEACHER`)*
- `POST /api/v1/assignments/{assignmentId}/publish` *(`TEACHER`)*
- `PATCH /api/v1/assignments/{assignmentId}/lock` body `{ "locked": true }` *(`TEACHER`)*
- `PATCH /api/v1/assignments/{assignmentId}/archive` *(`TEACHER`)*
- `POST /api/v1/assignments/{assignmentId}/files` (`multipart/form-data`) *(`TEACHER`)*
- `DELETE /api/v1/assignments/{assignmentId}/files/{fileId}` *(`TEACHER`)* → `204 No Content`
- `GET /api/v1/assignment-files/{fileId}/download` → hỗ trợ **`ETag`/`If-None-Match` (`304`)** & **`Accept-Ranges`/`Range` (`206`)**

---

## 6. Nộp bài & Tải bài (`Hiệp H2-2`)

### `POST /api/v1/assignments/{assignmentId}/submissions` *(`STUDENT`, `multipart/form-data`)*
- `clientRequestId`: UUIDv4 chống nộp trùng
- `files`: 1–5 tệp (tổng ≤ 50 MiB)

Response `201 Created` (hoặc `200 OK` khi retry cùng `clientRequestId` và cùng `assignmentId`): `SubmissionDto`.

### `GET /api/v1/assignments/{assignmentId}/submissions`
- `TEACHER` sở hữu lớp: toàn bộ SV (kèm `Chưa nộp`) & lịch sử `AttemptNo`.
- `STUDENT`: **chỉ trả bài của chính mình** (chống IDOR).

### `GET /api/v1/my-submissions` *(`STUDENT`)*
- Trả danh sách bản nộp mới nhất (`SubmissionDto`) của chính sinh viên đang đăng nhập.

### `POST /api/v1/assignments/{assignmentId}/students/{studentId}/revision-requests` *(`TEACHER`)* → `201 Created` (`RevisionRequestDto`)

### `GET /api/v1/submission-files/{fileId}/download`
- Kiểm tra quyền sở hữu; hỗ trợ **`ETag`/`304`** và **`Range`/`206`**.

---

## 7. Chấm điểm & Xuất dữ liệu (`Hiệp H2-3`)

- `PUT /api/v1/submissions/{submissionId}/grade` body `{ "score": 9.25, "feedback": "..." }` → `DRAFT`
- `POST /api/v1/submissions/{submissionId}/grade/publish` → `PUBLISHED`
- `GET /api/v1/assignments/{assignmentId}/export?type=grades` → **CSV UTF-8 BOM**, chống formula injection (`=`, `+`, `-`, `@`, `\t`, `\r`)
- `GET /api/v1/assignments/{assignmentId}/export?type=files` → **ZIP** (`Transfer-Encoding: chunked`, `Deflater.BEST_SPEED`)

---

## 8. Mẫu lỗi RFC 7807 (`ProblemDetail`)
```json
{
  "type": "about:blank",
  "title": "Content Too Large",
  "status": 413,
  "detail": "Tổng dung lượng tệp vượt quá giới hạn cho phép (50 MiB).",
  "code": "PAYLOAD_TOO_LARGE",
  "timestamp": "2026-12-21T08:20:00.000Z"
}
```
