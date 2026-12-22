-- ============================================================================
-- scripts/setup-db.sql
-- Khoi tao CSDL MySQL 8.0+ local (127.0.0.1:3306) va phan quyen 2 tai khoan:
--   1. migration_admin: chay Flyway migration & mysqldump
--   2. app_user: CRUD tren 13 bang nghiep vu, CHI SELECT/INSERT tren AuditLogs
--
-- Thiet ke idempotent (an toan chay nhieu lan, khong vang ERROR 1146 o Luot 1):
--   - Luot 1 (truoc Flyway): tao DB utf8mb4_0900_as_ci + 2 user + cap quyen migration_admin
--   - Chay Flyway V1__init.sql & V2__seed_demo.sql (./scripts/start.sh --migrate)
--   - Luot 2 (sau Flyway): tu dong cap quyen chi tiet tung bang cho app_user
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

-- 4. Cap quyen cap bang cho app_user neu cac bang da duoc Flyway khoi tao
USE assignment_lan;

DROP PROCEDURE IF EXISTS sp_grant_app_user_privileges;

DELIMITER $$
CREATE PROCEDURE sp_grant_app_user_privileges()
BEGIN
    DECLARE v_table VARCHAR(64);
    DECLARE v_done INT DEFAULT 0;
    DECLARE cur_crud CURSOR FOR
        SELECT TABLE_NAME
        FROM information_schema.TABLES
        WHERE TABLE_SCHEMA = 'assignment_lan'
          AND LOWER(TABLE_NAME) IN (
              'users',
              'subjects',
              'classes',
              'classmembers',
              'assignments',
              'assignmentallowedextensions',
              'assignmentfiles',
              'revisionrequests',
              'submissions',
              'submissionfiles',
              'grades',
              'notifications',
              'notificationrecipients'
          );
    DECLARE CONTINUE HANDLER FOR NOT FOUND SET v_done = 1;

    OPEN cur_crud;
    grant_loop: LOOP
        FETCH cur_crud INTO v_table;
        IF v_done = 1 THEN
            LEAVE grant_loop;
        END IF;

        SET @sql_ip = CONCAT('GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.`', v_table, '` TO ''app_user''@''127.0.0.1''');
        PREPARE stmt_ip FROM @sql_ip;
        EXECUTE stmt_ip;
        DEALLOCATE PREPARE stmt_ip;

        SET @sql_lo = CONCAT('GRANT SELECT, INSERT, UPDATE, DELETE ON assignment_lan.`', v_table, '` TO ''app_user''@''localhost''');
        PREPARE stmt_lo FROM @sql_lo;
        EXECUTE stmt_lo;
        DEALLOCATE PREPARE stmt_lo;
    END LOOP;
    CLOSE cur_crud;

    -- 5. AuditLogs: app_user CHI duoc doc va ghi moi (tuyet doi khong co UPDATE/DELETE)
    SELECT TABLE_NAME INTO @audit_tbl
    FROM information_schema.TABLES
    WHERE TABLE_SCHEMA = 'assignment_lan'
      AND LOWER(TABLE_NAME) = 'auditlogs'
    LIMIT 1;

    IF @audit_tbl IS NOT NULL THEN
        SET @sql_audit_ip = CONCAT('GRANT SELECT, INSERT ON assignment_lan.`', @audit_tbl, '` TO ''app_user''@''127.0.0.1''');
        PREPARE stmt_aip FROM @sql_audit_ip;
        EXECUTE stmt_aip;
        DEALLOCATE PREPARE stmt_aip;

        SET @sql_audit_lo = CONCAT('GRANT SELECT, INSERT ON assignment_lan.`', @audit_tbl, '` TO ''app_user''@''localhost''');
        PREPARE stmt_alo FROM @sql_audit_lo;
        EXECUTE stmt_alo;
        DEALLOCATE PREPARE stmt_alo;
    END IF;
END$$
DELIMITER ;

CALL sp_grant_app_user_privileges();
DROP PROCEDURE IF EXISTS sp_grant_app_user_privileges;

FLUSH PRIVILEGES;
