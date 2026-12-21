-- ============================================================================
-- scripts/setup-db.sql
-- Khoi tao CSDL MySQL 8.0 local (127.0.0.1:3306) va phan quyen 2 tai khoan:
--   1. migration_admin: chay Flyway migration & mysqldump
--   2. app_user: CRUD tren 13 bang nghiep vu, CHI SELECT/INSERT tren AuditLogs
-- ============================================================================

-- 1. Tao Database voi collation phan biet dau tieng Viet (utf8mb4_0900_as_ci)
CREATE DATABASE IF NOT EXISTS assignment_lan
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_0900_as_ci;

-- 2. Tao 2 tai khoan chi cho phep ket noi noi bo (127.0.0.1 va localhost)
CREATE USER IF NOT EXISTS 'migration_admin'@'127.0.0.1' IDENTIFIED BY 'change_me_migration';
CREATE USER IF NOT EXISTS 'migration_admin'@'localhost' IDENTIFIED BY 'change_me_migration';

CREATE USER IF NOT EXISTS 'app_user'@'127.0.0.1' IDENTIFIED BY 'change_me_app';
CREATE USER IF NOT EXISTS 'app_user'@'localhost' IDENTIFIED BY 'change_me_app';

-- 3. Cap quyen cho migration_admin (Flyway + mysqldump)
GRANT ALL PRIVILEGES ON assignment_lan.* TO 'migration_admin'@'127.0.0.1';
GRANT ALL PRIVILEGES ON assignment_lan.* TO 'migration_admin'@'localhost';
GRANT PROCESS ON *.* TO 'migration_admin'@'127.0.0.1';
GRANT PROCESS ON *.* TO 'migration_admin'@'localhost';

-- 4. Cap quyen cho app_user: CRUD tren 13 bang nghiep vu (tuong minh tung bang)
--    Luu y: MySQL 8.0 yeu cau 14 bang ton tai truoc khi GRANT cap bang.
--    Chay setup-db.sql lan 1 de tao DB + 2 user, chay Flyway V1__init.sql,
--    sau do chay lai setup-db.sql lan 2 de hoan tat cap quyen cho app_user.
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.Users TO 'app_user'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.Subjects TO 'app_user'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.Classes TO 'app_user'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.ClassMembers TO 'app_user'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.Assignments TO 'app_user'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.AssignmentAllowedExtensions TO 'app_user'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.AssignmentFiles TO 'app_user'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.RevisionRequests TO 'app_user'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.Submissions TO 'app_user'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.SubmissionFiles TO 'app_user'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.Grades TO 'app_user'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.Notifications TO 'app_user'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.NotificationRecipients TO 'app_user'@'127.0.0.1';

GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.Users TO 'app_user'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.Subjects TO 'app_user'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.Classes TO 'app_user'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.ClassMembers TO 'app_user'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.Assignments TO 'app_user'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.AssignmentAllowedExtensions TO 'app_user'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.AssignmentFiles TO 'app_user'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.RevisionRequests TO 'app_user'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.Submissions TO 'app_user'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.SubmissionFiles TO 'app_user'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.Grades TO 'app_user'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.Notifications TO 'app_user'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.NotificationRecipients TO 'app_user'@'localhost';

-- 5. AuditLogs: app_user CHI duoc doc va ghi moi (tuyet doi khong co UPDATE/DELETE)
GRANT SELECT, INSERT ON assignment_lan.AuditLogs TO 'app_user'@'127.0.0.1';
GRANT SELECT, INSERT ON assignment_lan.AuditLogs TO 'app_user'@'localhost';

FLUSH PRIVILEGES;
