-- ============================================================================
-- V2__seed_demo.sql
-- Du lieu khoi tao cho He thong nop bai tap truc tuyen qua mang LAN:
--   - 1 ADMIN (admin / Demo@123), 1 TEACHER (gv.nguyen / Demo@123)
--   - 42 STUDENT thuc te (Username = Password = StudentCode = MSSV, BCrypt cost 10)
--   - Mon hoc: Lap trinh Mang may tinh + cap kiem chung dau tieng Viet ("Toán" vs "Toan")
--   - 1 lop hoc (JoinCode = NET2026A) gom day du 42 sinh vien ACTIVE
--   - 2 bai tap mau (1 bai PUBLISHED + duoi tep cho phep, 1 bai DRAFT)
-- ============================================================================

-- 1. Tai khoan ADMIN (1), TEACHER (1), STUDENT (42 sinh vien thuc te)
INSERT INTO Users (Username, PasswordHash, FullName, Role, StudentCode, Email, IsActive, MustChangePassword) VALUES
('admin',      '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'Quản trị hệ thống',       'ADMIN',   NULL,         NULL,                      TRUE, FALSE),
('gv.nguyen',  '$2a$10$PU3Ors8efyMSY3tGaed1HOgd125/V3ZaQBq6iMBSQxFFZF35A8cn.', 'ThS. Nguyễn Minh Quang',  'TEACHER', NULL,         'quang.nm@example.edu.vn', TRUE, FALSE),
('2380600016', '$2a$10$d.FDcFczGzpBX2iwumGwQ.8RKPif1tY3zrPuUISOUplKkxIs.0Sly', 'Nguyễn Tấn An',           'STUDENT', '2380600016', NULL,                      TRUE, FALSE),
('2380600176', '$2a$10$nawkOEB0HMYqSN9ZwWm0YOvvA/BTYdafrr.gjek4LPL2KV/.8OcBe', 'Trần Gia Bảo',            'STUDENT', '2380600176', NULL,                      TRUE, FALSE),
('2380600253', '$2a$10$Qpf3SlOV73ZBkgWVKYC7y.ykMgfc2EktD43.hCh4fve4YNbl5zsKG', 'Nguyễn Chí Cường',        'STUDENT', '2380600253', NULL,                      TRUE, FALSE),
('2380600260', '$2a$10$sPdgs6Xgxyzi6M7SSup/hu83EKFQhWVR6kT4KozAThdTG9/AsysSy', 'Nguyễn Vĩnh Cường',       'STUDENT', '2380600260', NULL,                      TRUE, FALSE),
('2380600274', '$2a$10$FW88g1G9.UAFhOjN0B.83.s.xFIcnL1JlWHlSwXxP3/w5xv.pkEde', 'Nguyễn Thành Danh',       'STUDENT', '2380600274', NULL,                      TRUE, FALSE),
('2380600275', '$2a$10$fhzvQSsHq9jxxgT2iVjjneiDTs9e8OlKKv5IKRjiVWVbpjB7TrZKC', 'Nguyễn Thành Danh',       'STUDENT', '2380600275', NULL,                      TRUE, FALSE),
('2380600326', '$2a$10$2jrRM77ArLnGUAm.6vXE3O4Yd5NccXbpEHBLwd31tAqVBmlDCXJBC', 'Đặng Nguyễn Anh Duy',     'STUDENT', '2380600326', NULL,                      TRUE, FALSE),
('2380600369', '$2a$10$cn.EM9KU49aRP2VSxUVw2O9LzdAcCgM/Wk1EsLqCUVKvrZ97rxrF2', 'Nguyễn Vũ Duy',           'STUDENT', '2380600369', NULL,                      TRUE, FALSE),
('2380600636', '$2a$10$lh1KRCNJtjEAoQvqJBDoOe23Vt3BjWTnBYN1mxo621VRMZCxaTyvS', 'Trần Thanh Hiệp',         'STUDENT', '2380600636', NULL,                      TRUE, FALSE),
('2380600707', '$2a$10$KEdo4HKR4L.9FlmDaBVrMO4PkzHVbgLF9XJDNkm7j0INMrXn.LAf.', 'Đinh Vy Hoàng',           'STUDENT', '2380600707', NULL,                      TRUE, FALSE),
('2380600886', '$2a$10$bhNRAaMGZfZ2KO4JxciVGuMopVDuAe8Zp92Z7UBLnpIPhkh3fYf8.', 'Trần Đức Huy',            'STUDENT', '2380600886', NULL,                      TRUE, FALSE),
('2280600871', '$2a$10$89uxPLsD8LEGoTmt9PqKheY5zSlohtwaGEr.AxAvMm/CdvBNGMAFy', 'Bùi Bảo Hân',             'STUDENT', '2280600871', NULL,                      TRUE, FALSE),
('2380600776', '$2a$10$Ob7yNwVGz1IN16apRrjaDuNp2IHg3IwHuTOff.1o.umYypEsbsi4y', 'Nguyễn Quốc Hùng',        'STUDENT', '2380600776', NULL,                      TRUE, FALSE),
('2380601073', '$2a$10$LKF3nzsEFdqGmzzy42N9i.mRSNMEg8YP4QQ0fxyG58NPW.3yJenXu', 'Nguyễn Võ Lê Khoa',       'STUDENT', '2380601073', NULL,                      TRUE, FALSE),
('2280601539', '$2a$10$d6GAJdnWIrU2BMDwir6/jeGAQl.6wyxZlr5TGd/S7BHEqqcXzCVKa', 'Phạm Đăng Khoa',          'STUDENT', '2280601539', NULL,                      TRUE, FALSE),
('2380601178', '$2a$10$6xYBD5LzpJZWBU/1pPygMed03ZTA7wyNoS0oiR.o6PMjRYFVaat2u', 'Nguyễn Đại Kỳ',           'STUDENT', '2380601178', NULL,                      TRUE, FALSE),
('2380601183', '$2a$10$nooE1K1FgNJD1idxOLf9Uu9d0iW8qCJ7O0al5O.410tQ0.Qlosx02', 'Nguyễn Viết Lãm',         'STUDENT', '2380601183', NULL,                      TRUE, FALSE),
('2380601292', '$2a$10$wBXWtC9.2Xm.WnlAMwgP9uX7dBuIj3LGtxWaI19nhAzvJzLIs1/Sa', 'Trần Ngọc Lợi',           'STUDENT', '2380601292', NULL,                      TRUE, FALSE),
('2380601350', '$2a$10$LFAYj4O.az5tpMSxsdR7L.Z.YO9vn5.TgQGztFM8BEnZVf//gZ3sm', 'Nguyễn Bảo Minh',         'STUDENT', '2380601350', NULL,                      TRUE, FALSE),
('2380601356', '$2a$10$X4W6E9bMyFeyQIDc0J3e1Oc/r2iop/izYNl/EbB7bubRJWmoY2Qfy', 'Nguyễn Lê Minh',          'STUDENT', '2380601356', NULL,                      TRUE, FALSE),
('2380601404', '$2a$10$3v08MaoYjIcJmT5JvIZJ9OkaSdJnUdXe9YA8VzyO2PsZVMNFSpVU.', 'Nguyễn Thành Nhất Nam',   'STUDENT', '2380601404', NULL,                      TRUE, FALSE),
('2380601416', '$2a$10$RxkuqyHOOeSMxkTdvwmwweRBXfQVix7Dw8hA601bz0YAaC6ZdbWSy', 'Vũ Đức Nam',              'STUDENT', '2380601416', NULL,                      TRUE, FALSE),
('2380601459', '$2a$10$gMcqPGCJ6vxSsxJF6cbh2uIgJJ/fsHqhVK7Gj2Kqm2z5d3BPGG5B.', 'Võ Trọng Nghĩa',          'STUDENT', '2380601459', NULL,                      TRUE, FALSE),
('2380613429', '$2a$10$AWPjZ/YaqLsl7sKrCtGkQO68qLJUh87rej8kv16VjUtTYg3ySKLMu', 'Hoàng Minh Nhật',         'STUDENT', '2380613429', NULL,                      TRUE, FALSE),
('2280602289', '$2a$10$HIGGsFeBDpZUFHoKnpgX7.c9/qr7X2japPMf0MxEatdW7rGpFzsju', 'Huỳnh Lâm Phát',          'STUDENT', '2280602289', NULL,                      TRUE, FALSE),
('2380601638', '$2a$10$t44/c5u1N8G0UKg8vY2s9uxK//01yTnAT7ys5x5sgTPu5EOCW4E/K', 'Nguyễn Tiến Phát',        'STUDENT', '2380601638', NULL,                      TRUE, FALSE),
('2380602158', '$2a$10$0kgTDz6g5xx1bGW8liiC1OhcFEaBUkTvmyPT9LUERr9mgrzfu3rzy', 'Nguyễn Đức Thuần',        'STUDENT', '2380602158', NULL,                      TRUE, FALSE),
('2380602069', '$2a$10$3L.I6XqpjvN5DM..SDC/J.cBHyEJfuz95uongW.afa5in4VYh7Jm6', 'Giang Quốc Thăng',        'STUDENT', '2380602069', NULL,                      TRUE, FALSE),
('2380602202', '$2a$10$bah2cjJiaQ0HOc822RL/bu3mcKxLClfJZeqcZXvy9XZOmY2/lgd.K', 'Tô Trần Thức',            'STUDENT', '2380602202', NULL,                      TRUE, FALSE),
('2380602211', '$2a$10$vgUaEui0tzrZEGYZBGoZhuMmh5XMU/xcNjSrJrflTT3qKs6ZPXmGq', 'Dương Thị Kiều Tiên',     'STUDENT', '2380602211', NULL,                      TRUE, FALSE),
('2380602223', '$2a$10$WYYU6J2HTpb9JY1UV66Gs.M5s2YU7FLV1Fia1IzAcx8AAGbrP47nO', 'Lê Hoàng Minh Tiến',      'STUDENT', '2380602223', NULL,                      TRUE, FALSE),
('2380602491', '$2a$10$60xz4qbrE1VaWDRgkiLMseK8VjAPwTcbqI4Mf3eWfsi8wXaE.Enq.', 'Trần Võ Ngân Tuyền',      'STUDENT', '2380602491', NULL,                      TRUE, FALSE),
('2380602434', '$2a$10$HsXky/fLII/z82wEdDw85.RzK1ByG30gzpAELkTPqfgZyYTfJ/pau', 'Châu Tuấn',               'STUDENT', '2380602434', NULL,                      TRUE, FALSE),
('2380614241', '$2a$10$SAoxBulqjk9ZYdI9hgKu5eMeYljR3/s9gaj5uVfHTqDS7WdLpgSO6', 'Phan Quốc Tuấn',          'STUDENT', '2380614241', NULL,                      TRUE, FALSE),
('2380614638', '$2a$10$HvaqxSKjdMUGr535uS7aCeyuh.79l3jGKNJwC1bpf0ni8dfO/OLFG', 'Vũ Việt Tân',             'STUDENT', '2380614638', NULL,                      TRUE, FALSE),
('2380602520', '$2a$10$basrJpGpWj5/33yB7n1hSuTH006QREpOb6FzD3Io9qX7juBOus41C', 'Lê Huỳnh Khánh Vi',       'STUDENT', '2380602520', NULL,                      TRUE, FALSE),
('2380602562', '$2a$10$5RZyvRxWfAj7EZrSn6VW7eKLUvFoqo0pm2mCt2XhDAbgnKj78sWA6', 'Phạm Quang Vinh',         'STUDENT', '2380602562', NULL,                      TRUE, FALSE),
('2380602539', '$2a$10$GsfhvkWoWP2C1POOyTrneu63vHJwe1wzYtPUvu/QpFJ119NVyEJuW', 'Nguyễn Quốc Việt',        'STUDENT', '2380602539', NULL,                      TRUE, FALSE),
('2380614554', '$2a$10$/4qQoYl/QKoDKm8PMWnUSe/oXRGXHYLgSWrDTqCeWWLNyXr.mHEY6', 'Đoàn Thị Ngọc Vân',       'STUDENT', '2380614554', NULL,                      TRUE, FALSE),
('2380614659', '$2a$10$KjZkVoD8e9Mdk5sNQJif.ubdHMXzjHbHH9KLhziQfe01Zrb/g2kpC', 'Huỳnh Thanh Văn',         'STUDENT', '2380614659', NULL,                      TRUE, FALSE),
('2380600402', '$2a$10$Tn8/0cd9KUwMPU.mfUmpmOvvE.BQykDkCYhyiUZFmm7xyBLXfInRS', 'Đỗ Đức Đại',              'STUDENT', '2380600402', NULL,                      TRUE, FALSE),
('2380600423', '$2a$10$uM.IcCXu2whOJPDvPVOlwuhIxMdCCW25rUK6dUQtQIC87E6soQpgO', 'Huỳnh Ngọc Đạt',          'STUDENT', '2380600423', NULL,                      TRUE, FALSE);

-- 2. Danh muc 25 mon hoc thuc te trong chuong trinh dao tao
INSERT INTO Subjects (SubjectName) VALUES
('Lập trình mạng máy tính'),
('Thực hành lập trình mạng máy tính'),
('Lập trình trên thiết bị di động'),
('Đồ án chuyên ngành Công nghệ thông tin'),
('Cơ sở dữ liệu nâng cao'),
('Quản lý dự án công nghệ thông tin'),
('Công nghệ phần mềm'),
('Lập trình Web'),
('Thực hành lập trình Web'),
('Phân tích thiết kế hệ thống'),
('Thực hành phân tích thiết kế hệ thống'),
('Thực hành phân tích thiết kế theo hướng đối tượng'),
('Đồ án cơ sở công nghệ thông tin'),
('Bảo mật thông tin'),
('Thực hành bảo mật thông tin'),
('Thực hành bảo mật thông tin nâng cao'),
('Thực hành phát triển phần mềm mã nguồn mở'),
('Trí tuệ nhân tạo'),
('Lập trình trên môi trường Windows'),
('Thực hành lập trình trên môi trường Windows'),
('Phân tích và quản trị cơ sở dữ liệu'),
('Thực hành quản trị cơ sở dữ liệu'),
('Kinh tế chính trị Mác - Lênin'),
('Chủ nghĩa xã hội khoa học'),
('Bóng chuyền 3');

-- 3. Lop hoc (JoinCode = NET2026A)
INSERT INTO Classes (TeacherId, SubjectId, ClassName, Description, JoinCode, Status)
VALUES (
    (SELECT UserId FROM Users WHERE Username = 'gv.nguyen'),
    (SELECT SubjectId FROM Subjects WHERE SubjectName = 'Lập trình mạng máy tính'),
    'Lập trình mạng máy tính - N01',
    'Lớp thực hành Lập trình Mạng máy tính (Socket UDP/TCP, HTTP/1.1, LAN)',
    'NET2026A',
    'ACTIVE'
);

-- 4. Nap day du 42 sinh vien thuc te vao lop NET2026A (Status = ACTIVE)
INSERT INTO ClassMembers (ClassId, StudentId, Status)
SELECT
    (SELECT ClassId FROM Classes WHERE JoinCode = 'NET2026A'),
    u.UserId,
    'ACTIVE'
FROM Users u
WHERE u.Role = 'STUDENT';

-- 5. 2 bai tap (1 bai PUBLISHED dang mo nhan bai, 1 bai DRAFT)
INSERT INTO Assignments (ClassId, Title, Description, Status, IsLocked, DueAt, LateUntil, PublishedAt)
VALUES
(
    (SELECT ClassId FROM Classes WHERE JoinCode = 'NET2026A'),
    'Bài thực hành 03 — Lập trình Socket UDP/TCP & HTTP/1.1',
    'Xây dựng chương trình Client–Server chạy trong mạng LAN hỗ trợ dò tìm máy chủ bằng UDP Broadcast và tải/nộp tệp qua HTTP/1.1 Keep-Alive. Nộp báo cáo PDF kèm mã nguồn (tổng dung lượng ≤ 50 MiB, tối đa 5 tệp).',
    'PUBLISHED',
    FALSE,
    '2026-12-30 12:00:00.000',
    '2026-12-31 12:00:00.000',
    '2026-12-20 08:00:00.000'
),
(
    (SELECT ClassId FROM Classes WHERE JoinCode = 'NET2026A'),
    'Bài thực hành 04 — Đo tải LAN 1 Gbps vs Wi-Fi',
    'Thực nghiệm đo băng thông upload 50 MiB và độ trễ API giữa kết nối cáp Ethernet 1 Gbps và Wi-Fi trong mạng LAN nội bộ.',
    'DRAFT',
    FALSE,
    '2026-12-31 18:00:00.000',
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
