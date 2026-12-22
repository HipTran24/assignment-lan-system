# THIẾT KẾ CƠ SỞ DỮ LIỆU, ERD & KIỂM CHỨNG HIỆU NĂNG (MySQL 8.0)

> **Hệ thống:** Nộp bài tập trực tuyến qua mạng LAN (`assignment-lan-system`)  
> **DBMS:** MySQL 8.0.46 (InnoDB, chạy cục bộ `127.0.0.1:3306`, **không mở ra LAN**)  
> **Collation mặc định:** `utf8mb4_0900_as_ci` (phân biệt dấu tiếng Việt `"Toán"` ≠ `"Toan"`, không phân biệt hoa/thường)  
> **Thời gian:** Lưu UTC `DATETIME(3)` · **Migration:** Flyway (`V1__init.sql`, `V2__seed_demo.sql`)

---

## 1. Sơ đồ ERD 14 bảng (0 khóa ngoại vòng)

```mermaid
erDiagram
    Users ||--o{ Classes : "TeacherId (giảng dạy)"
    Subjects ||--o{ Classes : "SubjectId (thuộc môn)"
    Classes ||--o{ ClassMembers : "ClassId"
    Users ||--o{ ClassMembers : "StudentId"
    Classes ||--o{ Assignments : "ClassId"
    Assignments ||--o{ AssignmentAllowedExtensions : "AssignmentId"
    Assignments ||--o{ AssignmentFiles : "AssignmentId"
    Assignments ||--o{ RevisionRequests : "AssignmentId"
    Users ||--o{ RevisionRequests : "StudentId"
    Assignments ||--o{ Submissions : "AssignmentId"
    Users ||--o{ Submissions : "StudentId"
    RevisionRequests |o--o| Submissions : "RevisionRequestId (UK, NULL)"
    Submissions ||--o{ SubmissionFiles : "SubmissionId"
    Submissions ||--o| Grades : "SubmissionId (UK)"
    Classes |o--o{ Notifications : "ClassId (NULL)"
    Assignments |o--o{ Notifications : "AssignmentId (NULL)"
    Notifications ||--o{ NotificationRecipients : "NotificationId"
    Users ||--o{ NotificationRecipients : "UserId"
    Users |o--o{ AuditLogs : "ActorId (NULL)"

    Users {
        BIGINT UserId PK
        VARCHAR Username UK
        VARCHAR PasswordHash
        VARCHAR FullName
        VARCHAR Role
        VARCHAR StudentCode UK
        VARCHAR Email
        BOOLEAN IsActive
        BOOLEAN MustChangePassword
        INT FailedLoginCount
        DATETIME LockedUntil
        DATETIME CreatedAt
    }

    Subjects {
        BIGINT SubjectId PK
        VARCHAR SubjectName UK
    }

    Classes {
        BIGINT ClassId PK
        BIGINT TeacherId FK
        BIGINT SubjectId FK
        VARCHAR ClassName
        TEXT Description
        VARCHAR JoinCode UK
        VARCHAR Status
        DATETIME CreatedAt
    }

    ClassMembers {
        BIGINT ClassId PK,FK
        BIGINT StudentId PK,FK
        VARCHAR Status
        DATETIME JoinedAt
        DATETIME RemovedAt
    }

    Assignments {
        BIGINT AssignmentId PK
        BIGINT ClassId FK
        VARCHAR Title
        TEXT Description
        VARCHAR Status
        BOOLEAN IsLocked
        DATETIME DueAt
        DATETIME LateUntil
        DATETIME PublishedAt
        DATETIME CreatedAt
        DATETIME UpdatedAt
    }

    AssignmentAllowedExtensions {
        BIGINT AssignmentId PK,FK
        VARCHAR Extension PK
    }

    AssignmentFiles {
        BIGINT AssignmentFileId PK
        BIGINT AssignmentId FK
        VARCHAR OriginalName
        VARCHAR StorageKey UK
        BIGINT SizeBytes
        CHAR Sha256
        DATETIME CreatedAt
    }

    RevisionRequests {
        BIGINT RevisionRequestId PK
        BIGINT AssignmentId FK
        BIGINT StudentId FK
        BIGINT SourceSubmissionId
        DATETIME DueAt
        TEXT Reason
        DATETIME RequestedAt
    }

    Submissions {
        BIGINT SubmissionId PK
        BIGINT AssignmentId FK
        BIGINT StudentId FK
        INT AttemptNo
        CHAR ClientRequestId
        DATETIME SubmittedAt
        DATETIME DueAtSnapshot
        BIGINT RevisionRequestId UK,FK
    }

    SubmissionFiles {
        BIGINT SubmissionFileId PK
        BIGINT SubmissionId FK
        VARCHAR OriginalName
        VARCHAR StorageKey UK
        BIGINT SizeBytes
        CHAR Sha256
        DATETIME CreatedAt
    }

    Grades {
        BIGINT GradeId PK
        BIGINT SubmissionId UK,FK
        DECIMAL Score
        TEXT Feedback
        VARCHAR Status
        DATETIME UpdatedAt
        DATETIME PublishedAt
    }

    Notifications {
        BIGINT NotificationId PK
        BIGINT ClassId FK
        BIGINT AssignmentId FK
        VARCHAR Type
        VARCHAR Title
        TEXT Message
        DATETIME CreatedAt
    }

    NotificationRecipients {
        BIGINT NotificationId PK,FK
        BIGINT UserId PK,FK
        DATETIME ReadAt
    }

    AuditLogs {
        BIGINT LogId PK
        BIGINT ActorId FK
        VARCHAR Action
        VARCHAR TargetType
        BIGINT TargetId
        VARCHAR IpAddress
        TEXT Description
        DATETIME CreatedAt
    }
```

> **Cách xuất ảnh ERD độ nét cao cho báo cáo Word/Slide bằng MySQL Workbench:**  
> Mở MySQL Workbench → menu **Database → Reverse Engineer...** → chọn kết nối `Local instance MySQL80` → tích chọn schema **`assignment_lan`** → **Execute** → **File → Export → Export as PNG**.

---

## 2. Bảng kiểm chứng chuẩn hóa 3NF (1NF → 2NF → 3NF)

| # | Tên bảng | Khóa chính (PK) | Đạt 1NF | Đạt 2NF | Đạt 3NF (Không phụ thuộc bắc cầu) |
| :-: | :--- | :--- | :--- | :--- | :--- |
| 1 | `Users` | `UserId` | Mọi thuộc tính nguyên tố | PK đơn | Mọi cột phụ thuộc trực tiếp `UserId`; ràng buộc `StudentCode` theo `Role` bằng `CHECK` |
| 2 | `Subjects` | `SubjectId` | Tách danh mục môn học khỏi `Classes` | PK đơn | Chỉ lưu `SubjectName` duy nhất (phân biệt dấu tiếng Việt) |
| 3 | `Classes` | `ClassId` | Không lặp danh sách SV hay môn | PK đơn | Chỉ tham chiếu `TeacherId`, `SubjectId` (không lưu lặp tên GV hay tên môn) |
| 4 | `ClassMembers` | `(ClassId, StudentId)` | Tách quan hệ N–N giữa lớp & SV | `Status`, `JoinedAt`, `RemovedAt` phụ thuộc cả cặp `(ClassId, StudentId)` | Không phụ thuộc bắc cầu |
| 5 | `Assignments` | `AssignmentId` | Không lưu chuỗi đuôi tệp hay danh sách tệp đề | PK đơn | Chỉ giữ thuộc tính của bài tập; `CHECK (LateUntil IS NULL OR LateUntil > DueAt)` |
| 6 | `AssignmentAllowedExtensions` | `(AssignmentId, Extension)` | Tách danh sách đuôi tệp đa trị thành từng dòng | Toàn bộ là khóa | Không có thuộc tính ngoài khóa |
| 7 | `AssignmentFiles` | `AssignmentFileId` | Mỗi tệp đề là 1 dòng riêng | PK đơn | Metadata tệp (`OriginalName`, `StorageKey`, `SizeBytes`, `Sha256`) phụ thuộc trực tiếp `AssignmentFileId` |
| 8 | `RevisionRequests` | `RevisionRequestId` | Tách yêu cầu nộp lại riêng | PK đơn | `SourceSubmissionId` lưu tham chiếu tùy chọn không tạo FK vòng về `Submissions` |
| 9 | `Submissions` | `SubmissionId` | Tách nhiều tệp nộp ra `SubmissionFiles` | PK đơn | Lưu `DueAtSnapshot` (ảnh chụp hạn nộp tại thời điểm nộp để giữ nguyên lịch sử nếu GV đổi hạn sau) |
| 10 | `SubmissionFiles` | `SubmissionFileId` | Mỗi tệp bài nộp là 1 dòng riêng (1–5 tệp/lần) | PK đơn | Phụ thuộc trực tiếp `SubmissionFileId` |
| 11 | `Grades` | `GradeId` (`SubmissionId` UK) | Tách riêng điểm số khỏi `Submissions` (quan hệ 1–0..1) | PK đơn | `Score`, `Feedback`, `Status`, `PublishedAt` phụ thuộc trực tiếp `GradeId`/`SubmissionId` |
| 12 | `Notifications` | `NotificationId` | Tách người nhận ra `NotificationRecipients` | PK đơn | Ràng buộc `CHECK` đảm bảo `CLASS_NOTICE` ↔ `ClassId` và 4 loại còn lại ↔ `AssignmentId` |
| 13 | `NotificationRecipients` | `(NotificationId, UserId)` | Tách quan hệ N–N thông báo ↔ SV | `ReadAt` phụ thuộc cả cặp `(NotificationId, UserId)` | Không phụ thuộc bắc cầu |
| 14 | `AuditLogs` | `LogId` | Mọi trường sự kiện nguyên tố | PK đơn | Lưu nhật ký chỉ ghi thêm (`append-only`), không sửa/xóa |

**Giải pháp loại bỏ khóa ngoại vòng (`0 circular FK`):**  
`Submissions.RevisionRequestId` có khóa ngoại duy nhất (`NULL UNIQUE FK`) trỏ tới `RevisionRequests(RevisionRequestId)` để đánh dấu yêu cầu nộp lại đã hoàn thành. Ngược lại, `RevisionRequests.SourceSubmissionId` chỉ lưu `BIGINT NULL` để tham khảo bài nộp cũ chứ không gắn FK ngược về `Submissions`, giúp thứ tự tạo bảng, xóa bảng và `mysqldump`/restore luôn sạch và không cần tắt `FOREIGN_KEY_CHECKS`.

---

## 3. Kết quả kiểm chứng hiệu năng truy vấn nóng (`EXPLAIN` trên MySQL 8.0.46)

Chạy trực tiếp trên CSDL `assignment_lan` bằng tài khoản `app_user`:

| Truy vấn nóng | Chỉ mục được dùng (`key`) | Kiểu quét (`type`) | `Extra` | Đánh giá |
| :--- | :--- | :--- | :--- | :--- |
| `Classes WHERE TeacherId = ? AND Status = 'ACTIVE'` | `IDX_Classes_TeacherId_Status` | `ref` | *(none)* | Dùng đúng composite index, không quét toàn bảng |
| `ClassMembers WHERE StudentId = ? AND Status = 'ACTIVE'` | `IDX_ClassMembers_StudentId_Status` | `ref` | `Using index` | **Covering index** (đọc trực tiếp trên B-Tree index) |
| `Assignments WHERE ClassId = ? AND Status = 'PUBLISHED' ORDER BY DueAt` | `IDX_Assignments_ClassId_Status_DueAt` | `ref` | *(none)* | Đọc đúng thứ tự `DueAt`, **không `Using filesort`** |
| `Submissions WHERE AssignmentId = ? AND StudentId = ? ORDER BY AttemptNo DESC` | `UK_Submissions_Assignment_Student_Attempt` | `ref` | `Backward index scan` | Quét ngược index lấy lần nộp mới nhất, **không `filesort`** |
| `Submissions WHERE StudentId = ? AND ClientRequestId = ?` | `UK_Submissions_Student_ClientRequest` | `const` | `const table` | Tra cứu chống nộp trùng **O(1)** |
| `AuditLogs ORDER BY CreatedAt DESC LIMIT 20` | `IDX_AuditLogs_CreatedAt` *(khi bảng lớn)* | `index` | *(none)* | Index `CreatedAt DESC` đã có sẵn; khi bảng chỉ có 1 dòng mẫu optimizer chọn `ALL` (1 row) là bình thường |

---

## 4. Kiểm chứng phân quyền CSDL & Diễn tập Backup/Restore (`TC15`)

### 4.1. Nguyên tắc đặc quyền tối thiểu (`scripts/setup-db.sql`)
- **`migration_admin`** (`127.0.0.1` / `localhost`): chạy Flyway (`V1`, `V2`) và `mysqldump` (`PROCESS` + `assignment_lan.*`).
- **`app_user`** (`127.0.0.1` / `localhost`): CRUD trên 13 bảng nghiệp vụ; **chỉ `SELECT, INSERT` trên `AuditLogs`**.
- Đã kiểm chứng tự động bằng JUnit (`DatabaseSchemaIntegrationTest`):
  - `DELETE FROM AuditLogs` → bị MySQL chặn: `DELETE command denied to user 'app_user'@'localhost' for table 'auditlogs'`.
  - `UPDATE AuditLogs` → bị MySQL chặn: `UPDATE command denied to user 'app_user'@'localhost' for table 'auditlogs'`.
  - `SELECT ('Toán' = 'Toan' COLLATE utf8mb4_0900_as_ci)` → trả về `0` (phân biệt dấu tiếng Việt chính xác).

### 4.2. Kết quả diễn tập Backup & Restore (`TC15`)
- Chạy `scripts/backup.ps1` → tạo gói `data/backups/backup_20261221_122524/` gồm `database.sql`, `storage.zip`, `storage-sha256.txt`, `manifest.json` (tự động giữ tối đa 7 bản gần nhất).
- Chạy `scripts/restore.ps1 -TargetDb "assignment_lan_restore_test" -TargetStorage ".\data\restore_test_storage" -Force` (hoặc trên macOS: `DB_NAME=assignment_lan_restore_test STORAGE_BASE_DIR=/tmp/restore_test ./scripts/restore.sh --force`):
  - Xác minh SHA-256 của `database.sql` theo `manifest.json`: **khớp 100%**.
  - Khôi phục toàn bộ 14 bảng vào MySQL 8.0 (`utf8mb4`): **thành công**.
  - Giải nén và đối chiếu SHA-256 từng tệp lưu trữ: **khớp 100% (2/2 tệp mẫu) → `TC15 PASS`**.
