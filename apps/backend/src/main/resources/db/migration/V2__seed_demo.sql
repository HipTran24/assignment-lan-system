-- ============================================================================
-- V2__seed_demo.sql
-- Du lieu mau demo cho do an He thong nop bai tap truc tuyen qua mang LAN:
--   - 1 ADMIN (admin), 1 TEACHER (gv.nguyen), 40 STUDENT (sv220001..sv220040)
--   - Mat khau dung chung cho tat ca tai khoan demo: Demo@123
--     (BCrypt cost 10: $2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.)
--   - Mon hoc: Lap trinh Mang may tinh + cap kiem chung dau tieng Viet ("Toán" vs "Toan")
--   - 1 lop hoc (JoinCode = NET2026A) gom 40 sinh vien ACTIVE
--   - 2 bai tap mau (1 bai PUBLISHED + duoi tep cho phep, 1 bai DRAFT)
-- ============================================================================

-- 1. Tai khoan ADMIN (1), TEACHER (1), STUDENT (40)
INSERT INTO Users (Username, PasswordHash, FullName, Role, StudentCode, Email, IsActive, MustChangePassword) VALUES
('admin',     '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Quản trị hệ thống',       'ADMIN',   NULL,     NULL,                          TRUE, FALSE),
('gv.nguyen', '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'ThS. Nguyễn Minh Quang',  'TEACHER', NULL,     'quang.nm@example.edu.vn',     TRUE, FALSE),
('sv220001',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Trần Thanh Hiệp',         'STUDENT', '220001', 'hiep.220001@example.edu.vn',  TRUE, FALSE),
('sv220002',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Nguyễn Hoài An',          'STUDENT', '220002', 'an.220002@example.edu.vn',    TRUE, FALSE),
('sv220003',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Lê Thủy Tiên',            'STUDENT', '220003', 'tien.220003@example.edu.vn',  TRUE, FALSE),
('sv220004',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Phạm Gia Bảo',            'STUDENT', '220004', 'bao.220004@example.edu.vn',   TRUE, FALSE),
('sv220005',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Võ Minh Anh',             'STUDENT', '220005', 'sv220005@example.edu.vn',     TRUE, FALSE),
('sv220006',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Đặng Quốc Huy',           'STUDENT', '220006', 'sv220006@example.edu.vn',     TRUE, FALSE),
('sv220007',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Bùi Thảo Vy',             'STUDENT', '220007', 'sv220007@example.edu.vn',     TRUE, FALSE),
('sv220008',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Hoàng Đức Mạnh',          'STUDENT', '220008', 'sv220008@example.edu.vn',     TRUE, FALSE),
('sv220009',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Đỗ Ngọc Hân',             'STUDENT', '220009', 'sv220009@example.edu.vn',     TRUE, FALSE),
('sv220010',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Ngô Tuấn Kiệt',           'STUDENT', '220010', 'sv220010@example.edu.vn',     TRUE, FALSE),
('sv220011',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Dương Khánh Linh',        'STUDENT', '220011', 'sv220011@example.edu.vn',     TRUE, FALSE),
('sv220012',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Lý Hoàng Nam',            'STUDENT', '220012', 'sv220012@example.edu.vn',     TRUE, FALSE),
('sv220013',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Phan Thu Hà',             'STUDENT', '220013', 'sv220013@example.edu.vn',     TRUE, FALSE),
('sv220014',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Vũ Quang Khải',           'STUDENT', '220014', 'sv220014@example.edu.vn',     TRUE, FALSE),
('sv220015',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Trịnh Mai Phương',        'STUDENT', '220015', 'sv220015@example.edu.vn',     TRUE, FALSE),
('sv220016',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Đinh Thành Đạt',          'STUDENT', '220016', 'sv220016@example.edu.vn',     TRUE, FALSE),
('sv220017',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Hồ Bảo Ngọc',             'STUDENT', '220017', 'sv220017@example.edu.vn',     TRUE, FALSE),
('sv220018',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Lương Tiến Dũng',         'STUDENT', '220018', 'sv220018@example.edu.vn',     TRUE, FALSE),
('sv220019',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Cao Mỹ Duyên',            'STUDENT', '220019', 'sv220019@example.edu.vn',     TRUE, FALSE),
('sv220020',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Trương Nhật Minh',        'STUDENT', '220020', 'sv220020@example.edu.vn',     TRUE, FALSE),
('sv220021',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Tạ Minh Thư',             'STUDENT', '220021', 'sv220021@example.edu.vn',     TRUE, FALSE),
('sv220022',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Châu Văn Phúc',           'STUDENT', '220022', 'sv220022@example.edu.vn',     TRUE, FALSE),
('sv220023',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Mai Thanh Trúc',          'STUDENT', '220023', 'sv220023@example.edu.vn',     TRUE, FALSE),
('sv220024',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Quách Hữu Tài',           'STUDENT', '220024', 'sv220024@example.edu.vn',     TRUE, FALSE),
('sv220025',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Tô Hải Yến',              'STUDENT', '220025', 'sv220025@example.edu.vn',     TRUE, FALSE),
('sv220026',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Lâm Gia Huy',             'STUDENT', '220026', 'sv220026@example.edu.vn',     TRUE, FALSE),
('sv220027',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Huỳnh Kim Ngân',          'STUDENT', '220027', 'sv220027@example.edu.vn',     TRUE, FALSE),
('sv220028',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Nguyễn Trọng Nghĩa',      'STUDENT', '220028', 'sv220028@example.edu.vn',     TRUE, FALSE),
('sv220029',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Trần Lan Anh',            'STUDENT', '220029', 'sv220029@example.edu.vn',     TRUE, FALSE),
('sv220030',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Lê Công Vinh',            'STUDENT', '220030', 'sv220030@example.edu.vn',     TRUE, FALSE),
('sv220031',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Phạm Phương Thảo',        'STUDENT', '220031', 'sv220031@example.edu.vn',     TRUE, FALSE),
('sv220032',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Võ Hoàng Long',           'STUDENT', '220032', 'sv220032@example.edu.vn',     TRUE, FALSE),
('sv220033',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Đặng Minh Châu',          'STUDENT', '220033', 'sv220033@example.edu.vn',     TRUE, FALSE),
('sv220034',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Bùi Xuân Trường',         'STUDENT', '220034', 'sv220034@example.edu.vn',     TRUE, FALSE),
('sv220035',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Hoàng Tường Vi',          'STUDENT', '220035', 'sv220035@example.edu.vn',     TRUE, FALSE),
('sv220036',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Đỗ Quốc Bảo',             'STUDENT', '220036', 'sv220036@example.edu.vn',     TRUE, FALSE),
('sv220037',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Ngô Bích Ngọc',           'STUDENT', '220037', 'sv220037@example.edu.vn',     TRUE, FALSE),
('sv220038',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Dương Trung Hiếu',        'STUDENT', '220038', 'sv220038@example.edu.vn',     TRUE, FALSE),
('sv220039',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Lý Thanh Tâm',            'STUDENT', '220039', 'sv220039@example.edu.vn',     TRUE, FALSE),
('sv220040',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Phan Anh Quân',           'STUDENT', '220040', 'sv220040@example.edu.vn',     TRUE, FALSE);

-- 2. Danh muc mon hoc (gom cap "Toán" vs "Toan" kiem chung collation utf8mb4_0900_as_ci)
INSERT INTO Subjects (SubjectName) VALUES
('Lập trình Mạng máy tính'),
('Toán'),
('Toan');

-- 3. Lop hoc mau (JoinCode = NET2026A)
INSERT INTO Classes (TeacherId, SubjectId, ClassName, Description, JoinCode, Status)
VALUES (
    (SELECT UserId FROM Users WHERE Username = 'gv.nguyen'),
    (SELECT SubjectId FROM Subjects WHERE SubjectName = 'Lập trình Mạng máy tính'),
    'Lập trình Mạng máy tính - N01',
    'Lớp thực hành Lập trình Mạng máy tính (Socket UDP/TCP, HTTP/1.1, LAN)',
    'NET2026A',
    'ACTIVE'
);

-- 4. Nap 40 sinh vien vao lop NET2026A (Status = ACTIVE)
INSERT INTO ClassMembers (ClassId, StudentId, Status)
SELECT
    (SELECT ClassId FROM Classes WHERE JoinCode = 'NET2026A'),
    u.UserId,
    'ACTIVE'
FROM Users u
WHERE u.Role = 'STUDENT';

-- 5. 2 bai tap mau (1 bai PUBLISHED, 1 bai DRAFT)
INSERT INTO Assignments (ClassId, Title, Description, Status, IsLocked, DueAt, LateUntil, PublishedAt)
VALUES
(
    (SELECT ClassId FROM Classes WHERE JoinCode = 'NET2026A'),
    'Bài thực hành 03 — Lập trình Socket UDP/TCP & HTTP/1.1',
    'Xây dựng chương trình Client–Server chạy trong mạng LAN hỗ trợ dò tìm máy chủ bằng UDP Broadcast và tải/nộp tệp qua HTTP/1.1 Keep-Alive. Nộp báo cáo PDF kèm mã nguồn (tổng dung lượng ≤ 50 MiB, tối đa 5 tệp).',
    'PUBLISHED',
    FALSE,
    '2026-12-22 12:00:00.000',
    '2026-12-22 16:00:00.000',
    '2026-12-20 08:00:00.000'
),
(
    (SELECT ClassId FROM Classes WHERE JoinCode = 'NET2026A'),
    'Bài thực hành 04 — Đo tải LAN 1 Gbps vs Wi-Fi',
    'Thực nghiệm đo băng thông upload 50 MiB và độ trễ API giữa kết nối cáp Ethernet 1 Gbps và Wi-Fi trong mạng LAN nội bộ.',
    'DRAFT',
    FALSE,
    '2026-12-28 12:00:00.000',
    NULL,
    NULL
);

-- 6. Duoi tep cho phep cua Bai thuc hanh 03
INSERT INTO AssignmentAllowedExtensions (AssignmentId, Extension)
SELECT a.AssignmentId, ext.Extension
FROM Assignments a
CROSS JOIN (
    SELECT 'pdf'  AS Extension UNION ALL
    SELECT 'zip'  UNION ALL
    SELECT 'java' UNION ALL
    SELECT 'md'
) ext
WHERE a.Title = 'Bài thực hành 03 — Lập trình Socket UDP/TCP & HTTP/1.1';
