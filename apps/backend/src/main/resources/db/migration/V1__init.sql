-- ============================================================================
-- V1__init.sql
-- Schema 14 bang MySQL 8.0 chuan 3NF (0 khoa ngoai vong)
-- Collation mac dinh DB: utf8mb4_0900_as_ci | Thoi gian luu UTC: DATETIME(3)
-- ============================================================================

-- 1. Users
CREATE TABLE Users (
    UserId             BIGINT       NOT NULL AUTO_INCREMENT,
    Username           VARCHAR(50)  CHARACTER SET ascii COLLATE ascii_general_ci NOT NULL,
    PasswordHash       VARCHAR(255) NOT NULL,
    FullName           VARCHAR(100) NOT NULL,
    Role               VARCHAR(10)  NOT NULL,
    StudentCode        VARCHAR(20)  NULL,
    Email              VARCHAR(120) NULL,
    IsActive           BOOLEAN      NOT NULL DEFAULT TRUE,
    MustChangePassword BOOLEAN      NOT NULL DEFAULT FALSE,
    FailedLoginCount   INT          NOT NULL DEFAULT 0,
    LockedUntil        DATETIME(3)  NULL,
    CreatedAt          DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (UserId),
    UNIQUE KEY UK_Users_Username (Username),
    UNIQUE KEY UK_Users_StudentCode (StudentCode),
    CONSTRAINT CHK_Users_Role CHECK (Role IN ('ADMIN', 'TEACHER', 'STUDENT')),
    CONSTRAINT CHK_Users_StudentCode CHECK (
        (Role = 'STUDENT' AND StudentCode IS NOT NULL)
        OR (Role <> 'STUDENT' AND StudentCode IS NULL)
    ),
    CONSTRAINT CHK_Users_FailedLoginCount CHECK (FailedLoginCount >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

-- 2. Subjects
CREATE TABLE Subjects (
    SubjectId   BIGINT       NOT NULL AUTO_INCREMENT,
    SubjectName VARCHAR(100) NOT NULL,
    PRIMARY KEY (SubjectId),
    UNIQUE KEY UK_Subjects_SubjectName (SubjectName)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

-- 3. Classes
CREATE TABLE Classes (
    ClassId     BIGINT       NOT NULL AUTO_INCREMENT,
    TeacherId   BIGINT       NOT NULL,
    SubjectId   BIGINT       NOT NULL,
    ClassName   VARCHAR(150) NOT NULL,
    Description TEXT         NULL,
    JoinCode    VARCHAR(16)  NOT NULL,
    Status      VARCHAR(10)  NOT NULL DEFAULT 'ACTIVE',
    CreatedAt   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (ClassId),
    UNIQUE KEY UK_Classes_JoinCode (JoinCode),
    KEY IDX_Classes_TeacherId_Status (TeacherId, Status),
    KEY IDX_Classes_SubjectId (SubjectId),
    CONSTRAINT FK_Classes_Teacher FOREIGN KEY (TeacherId) REFERENCES Users (UserId),
    CONSTRAINT FK_Classes_Subject FOREIGN KEY (SubjectId) REFERENCES Subjects (SubjectId),
    CONSTRAINT CHK_Classes_Status CHECK (Status IN ('ACTIVE', 'ARCHIVED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

-- 4. ClassMembers
CREATE TABLE ClassMembers (
    ClassId   BIGINT      NOT NULL,
    StudentId BIGINT      NOT NULL,
    Status    VARCHAR(10) NOT NULL DEFAULT 'ACTIVE',
    JoinedAt  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    RemovedAt DATETIME(3) NULL,
    PRIMARY KEY (ClassId, StudentId),
    KEY IDX_ClassMembers_StudentId_Status (StudentId, Status),
    CONSTRAINT FK_ClassMembers_Class FOREIGN KEY (ClassId) REFERENCES Classes (ClassId),
    CONSTRAINT FK_ClassMembers_Student FOREIGN KEY (StudentId) REFERENCES Users (UserId),
    CONSTRAINT CHK_ClassMembers_Status CHECK (Status IN ('ACTIVE', 'REMOVED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

-- 5. Assignments
CREATE TABLE Assignments (
    AssignmentId BIGINT       NOT NULL AUTO_INCREMENT,
    ClassId      BIGINT       NOT NULL,
    Title        VARCHAR(200) NOT NULL,
    Description  TEXT         NULL,
    Status       VARCHAR(10)  NOT NULL DEFAULT 'DRAFT',
    IsLocked     BOOLEAN      NOT NULL DEFAULT FALSE,
    DueAt        DATETIME(3)  NOT NULL,
    LateUntil    DATETIME(3)  NULL,
    PublishedAt  DATETIME(3)  NULL,
    CreatedAt    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UpdatedAt    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (AssignmentId),
    KEY IDX_Assignments_ClassId_Status_DueAt (ClassId, Status, DueAt),
    CONSTRAINT FK_Assignments_Class FOREIGN KEY (ClassId) REFERENCES Classes (ClassId),
    CONSTRAINT CHK_Assignments_Status CHECK (Status IN ('DRAFT', 'PUBLISHED', 'ARCHIVED')),
    CONSTRAINT CHK_Assignments_LateUntil CHECK (LateUntil IS NULL OR LateUntil > DueAt)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

-- 6. AssignmentAllowedExtensions
CREATE TABLE AssignmentAllowedExtensions (
    AssignmentId BIGINT      NOT NULL,
    Extension    VARCHAR(20) NOT NULL,
    PRIMARY KEY (AssignmentId, Extension),
    CONSTRAINT FK_AssignmentAllowedExtensions_Assignment
        FOREIGN KEY (AssignmentId) REFERENCES Assignments (AssignmentId) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

-- 7. AssignmentFiles
CREATE TABLE AssignmentFiles (
    AssignmentFileId BIGINT       NOT NULL AUTO_INCREMENT,
    AssignmentId     BIGINT       NOT NULL,
    OriginalName     VARCHAR(255) NOT NULL,
    StorageKey       VARCHAR(255) NOT NULL,
    SizeBytes        BIGINT       NOT NULL,
    Sha256           CHAR(64)     NOT NULL,
    CreatedAt        DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (AssignmentFileId),
    UNIQUE KEY UK_AssignmentFiles_StorageKey (StorageKey),
    KEY IDX_AssignmentFiles_AssignmentId (AssignmentId),
    CONSTRAINT FK_AssignmentFiles_Assignment
        FOREIGN KEY (AssignmentId) REFERENCES Assignments (AssignmentId) ON DELETE CASCADE,
    CONSTRAINT CHK_AssignmentFiles_SizeBytes CHECK (SizeBytes > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

-- 8. RevisionRequests (0 khoa ngoai vong: SourceSubmissionId khong tro FK nguoc ve Submissions)
CREATE TABLE RevisionRequests (
    RevisionRequestId  BIGINT      NOT NULL AUTO_INCREMENT,
    AssignmentId       BIGINT      NOT NULL,
    StudentId          BIGINT      NOT NULL,
    SourceSubmissionId BIGINT      NULL,
    DueAt              DATETIME(3) NOT NULL,
    Reason             TEXT        NULL,
    RequestedAt        DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (RevisionRequestId),
    KEY IDX_RevisionRequests_Assignment_Student_DueAt (AssignmentId, StudentId, DueAt),
    CONSTRAINT FK_RevisionRequests_Assignment FOREIGN KEY (AssignmentId) REFERENCES Assignments (AssignmentId),
    CONSTRAINT FK_RevisionRequests_Student FOREIGN KEY (StudentId) REFERENCES Users (UserId)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

-- 9. Submissions
CREATE TABLE Submissions (
    SubmissionId      BIGINT      NOT NULL AUTO_INCREMENT,
    AssignmentId      BIGINT      NOT NULL,
    StudentId         BIGINT      NOT NULL,
    AttemptNo         INT         NOT NULL,
    ClientRequestId   CHAR(36)    NOT NULL,
    SubmittedAt       DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    DueAtSnapshot     DATETIME(3) NOT NULL,
    RevisionRequestId BIGINT      NULL,
    PRIMARY KEY (SubmissionId),
    UNIQUE KEY UK_Submissions_Assignment_Student_Attempt (AssignmentId, StudentId, AttemptNo),
    UNIQUE KEY UK_Submissions_Student_ClientRequest (StudentId, ClientRequestId),
    UNIQUE KEY UK_Submissions_RevisionRequestId (RevisionRequestId),
    CONSTRAINT FK_Submissions_Assignment FOREIGN KEY (AssignmentId) REFERENCES Assignments (AssignmentId),
    CONSTRAINT FK_Submissions_Student FOREIGN KEY (StudentId) REFERENCES Users (UserId),
    CONSTRAINT FK_Submissions_RevisionRequest FOREIGN KEY (RevisionRequestId) REFERENCES RevisionRequests (RevisionRequestId),
    CONSTRAINT CHK_Submissions_AttemptNo CHECK (AttemptNo > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

-- 10. SubmissionFiles
CREATE TABLE SubmissionFiles (
    SubmissionFileId BIGINT       NOT NULL AUTO_INCREMENT,
    SubmissionId     BIGINT       NOT NULL,
    OriginalName     VARCHAR(255) NOT NULL,
    StorageKey       VARCHAR(255) NOT NULL,
    SizeBytes        BIGINT       NOT NULL,
    Sha256           CHAR(64)     NOT NULL,
    CreatedAt        DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (SubmissionFileId),
    UNIQUE KEY UK_SubmissionFiles_StorageKey (StorageKey),
    KEY IDX_SubmissionFiles_SubmissionId (SubmissionId),
    CONSTRAINT FK_SubmissionFiles_Submission
        FOREIGN KEY (SubmissionId) REFERENCES Submissions (SubmissionId) ON DELETE CASCADE,
    CONSTRAINT CHK_SubmissionFiles_SizeBytes CHECK (SizeBytes > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

-- 11. Grades
CREATE TABLE Grades (
    GradeId      BIGINT       NOT NULL AUTO_INCREMENT,
    SubmissionId BIGINT       NOT NULL,
    Score        DECIMAL(4,2) NOT NULL,
    Feedback     TEXT         NULL,
    Status       VARCHAR(10)  NOT NULL DEFAULT 'DRAFT',
    UpdatedAt    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PublishedAt  DATETIME(3)  NULL,
    PRIMARY KEY (GradeId),
    UNIQUE KEY UK_Grades_SubmissionId (SubmissionId),
    CONSTRAINT FK_Grades_Submission FOREIGN KEY (SubmissionId) REFERENCES Submissions (SubmissionId),
    CONSTRAINT CHK_Grades_Score CHECK (Score >= 0.00 AND Score <= 10.00),
    CONSTRAINT CHK_Grades_Status CHECK (Status IN ('DRAFT', 'PUBLISHED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

-- 12. Notifications
CREATE TABLE Notifications (
    NotificationId BIGINT       NOT NULL AUTO_INCREMENT,
    ClassId        BIGINT       NULL,
    AssignmentId   BIGINT       NULL,
    Type           VARCHAR(30)  NOT NULL,
    Title          VARCHAR(200) NOT NULL,
    Message        TEXT         NOT NULL,
    CreatedAt      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (NotificationId),
    KEY IDX_Notifications_ClassId_CreatedAt (ClassId, CreatedAt DESC),
    KEY IDX_Notifications_AssignmentId_CreatedAt (AssignmentId, CreatedAt DESC),
    CONSTRAINT FK_Notifications_Class FOREIGN KEY (ClassId) REFERENCES Classes (ClassId),
    CONSTRAINT FK_Notifications_Assignment FOREIGN KEY (AssignmentId) REFERENCES Assignments (AssignmentId),
    CONSTRAINT CHK_Notifications_Type CHECK (
        Type IN (
            'CLASS_NOTICE',
            'ASSIGNMENT_PUBLISHED',
            'DEADLINE_CHANGED',
            'REVISION_REQUESTED',
            'GRADE_PUBLISHED'
        )
    ),
    CONSTRAINT CHK_Notifications_Target CHECK (
        (Type = 'CLASS_NOTICE' AND ClassId IS NOT NULL AND AssignmentId IS NULL)
        OR (Type <> 'CLASS_NOTICE' AND AssignmentId IS NOT NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

-- 13. NotificationRecipients
CREATE TABLE NotificationRecipients (
    NotificationId BIGINT      NOT NULL,
    UserId         BIGINT      NOT NULL,
    ReadAt         DATETIME(3) NULL,
    PRIMARY KEY (NotificationId, UserId),
    KEY IDX_NotificationRecipients_User_Read_Notif (UserId, ReadAt, NotificationId),
    CONSTRAINT FK_NotificationRecipients_Notification
        FOREIGN KEY (NotificationId) REFERENCES Notifications (NotificationId) ON DELETE CASCADE,
    CONSTRAINT FK_NotificationRecipients_User FOREIGN KEY (UserId) REFERENCES Users (UserId)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

-- 14. AuditLogs
CREATE TABLE AuditLogs (
    LogId       BIGINT      NOT NULL AUTO_INCREMENT,
    ActorId     BIGINT      NULL,
    Action      VARCHAR(50) NOT NULL,
    TargetType  VARCHAR(50) NULL,
    TargetId    BIGINT      NULL,
    IpAddress   VARCHAR(45) NULL,
    Description TEXT        NULL,
    CreatedAt   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (LogId),
    KEY IDX_AuditLogs_CreatedAt (CreatedAt DESC),
    KEY IDX_AuditLogs_ActorId_CreatedAt (ActorId, CreatedAt DESC),
    CONSTRAINT FK_AuditLogs_Actor FOREIGN KEY (ActorId) REFERENCES Users (UserId)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
