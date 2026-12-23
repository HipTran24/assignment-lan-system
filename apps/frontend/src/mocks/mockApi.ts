import {
  REAL_CLASS_STUDENTS,
  mockAssignments,
  mockClasses,
  mockJoinableClasses,
  mockSubjects,
  mockSubmissions,
  mockSystemStatus,
  mockUsers,
  type AssignmentDetailDto,
  type AssignmentFileDto,
  type AuditLogDto,
  type AuditLogPageDto,
  type ClassMemberDto,
  type ClassSummaryDto,
  type Role,
  type SubjectDto,
  type SubmissionDto,
  type SystemStatusDto,
  type UserDto,
} from './seedData';
import { createProblemDetail } from '../api/problemDetail';

const SESSION_STORAGE_KEY = 'lanclass_mock_user';
const MAX_FAILED_ATTEMPTS = 5;
const LOCK_DURATION_MS = 5 * 60 * 1000;

interface MockCredential {
  user: UserDto;
  passwords: string[];
}

const DEMO_CREDENTIALS: MockCredential[] = [
  { user: mockUsers.ADMIN, passwords: ['Demo@123', 'Admin@123', 'admin123', '123456'] },
  { user: mockUsers.TEACHER, passwords: ['Demo@123', 'Teacher@123', 'teacher123', '123456'] },
  ...REAL_CLASS_STUDENTS.map((s, idx) => ({
    user: {
      userId: 3 + idx,
      username: s.studentCode,
      fullName: s.fullName,
      role: 'STUDENT' as const,
      studentCode: s.studentCode,
      email: null,
      mustChangePassword: false,
    },
    passwords:
      s.studentCode === '2380600636'
        ? [s.studentCode, 'Demo@123', 'Student@123']
        : [s.studentCode],
  })),
];

const failedAttempts = new Map<string, { count: number; lockedUntil: number | null }>();

// Mutable in-memory mock state for interactive flows
let currentClasses: ClassSummaryDto[] = mockClasses.map((c) => ({ ...c }));
let allJoinableClasses: ClassSummaryDto[] = mockJoinableClasses.map((c) => ({ ...c }));
let currentSubjects: SubjectDto[] = mockSubjects.map((s) => ({ ...s }));
let currentAssignments: AssignmentDetailDto[] = mockAssignments.map((a) => ({
  ...a,
  files: a.files.map((f) => ({ ...f })),
  allowedExtensions: [...a.allowedExtensions],
}));

const membersByClass = new Map<number, ClassMemberDto[]>([
  [
    10,
    REAL_CLASS_STUDENTS.map((s, idx) => ({
      studentId: 3 + idx,
      studentCode: s.studentCode,
      fullName: s.fullName,
      email: null,
      status: 'ACTIVE' as const,
      joinedAt: '2026-12-20T09:00:00Z',
      removedAt: null,
    })),
  ],
]);

const submissionsByAssignment = new Map<number, SubmissionDto[]>([
  [101, mockSubmissions.map((s) => ({ ...s, files: s.files.map((f) => ({ ...f })) }))],
]);
const requestIdIndex = new Map<string, { assignmentId: number; submission: SubmissionDto }>([
  ...mockSubmissions.map(
    (s) => [s.clientRequestId, { assignmentId: 101, submission: s }] as const,
  ),
]);

const SEED_AUDIT_EVENTS: ReadonlyArray<{
  action: string;
  targetType: string;
  actorId: number | null;
  ip: string;
  desc: string;
}> = [
  {
    action: 'SUBMIT',
    targetType: 'SUBMISSION',
    actorId: 3,
    ip: '192.168.1.42',
    desc: 'Nộp bài thành công AttemptNo=2, 2 tệp (SHA-256 verified)',
  },
  {
    action: 'GRADE_PUBLISHED',
    targetType: 'SUBMISSION',
    actorId: 2,
    ip: '192.168.1.15',
    desc: 'Công bố điểm 9.25 cho bài nộp #1002',
  },
  {
    action: 'LOGIN_OK',
    targetType: 'USER',
    actorId: 3,
    ip: '192.168.1.42',
    desc: 'Đăng nhập thành công qua HTTP/1.1 LAN session',
  },
  {
    action: 'JOIN_CLASS',
    targetType: 'CLASS',
    actorId: 4,
    ip: '192.168.1.51',
    desc: 'Tham gia lớp Lập trình Mạng máy tính - N01 bằng mã NET2026A',
  },
  {
    action: 'ACCESS_DENIED',
    targetType: 'SUBMISSION',
    actorId: 5,
    ip: '192.168.1.63',
    desc: 'Truy cập trái phép GET /api/v1/submission-files/9003/download (IDOR blocked)',
  },
  {
    action: 'LOGIN_FAIL',
    targetType: 'USER',
    actorId: null,
    ip: '192.168.1.77',
    desc: 'Sai mật khẩu lần 3/5 cho tài khoản 2380600423',
  },
  {
    action: 'LOCK_USER',
    targetType: 'USER',
    actorId: 1,
    ip: '192.168.1.10',
    desc: 'Tạm khóa 5 phút do đăng nhập sai 5 lần liên tiếp',
  },
  {
    action: 'REMOVE_MEMBER',
    targetType: 'CLASS',
    actorId: 2,
    ip: '192.168.1.15',
    desc: 'Loại sinh viên #7 khỏi lớp #10 (Status=REMOVED, giữ lịch sử nộp)',
  },
  {
    action: 'DOWNLOAD',
    targetType: 'ASSIGNMENT',
    actorId: 3,
    ip: '192.168.1.42',
    desc: 'Tải tệp đề De_bai_TH03_Socket_HTTP.pdf (ETag/304 cache hit)',
  },
];

const MOCK_USERS_BY_ID: Record<number, { username: string; role: string }> = {
  1: { username: 'admin', role: 'ADMIN' },
  2: { username: 'gv.nguyen', role: 'TEACHER' },
  3: { username: '2380600016', role: 'STUDENT' },
};

let auditLogs: AuditLogDto[] = Array.from({ length: 48 }, (_, i) => {
  const tpl = SEED_AUDIT_EVENTS[i % SEED_AUDIT_EVENTS.length];
  const ts = new Date(Date.UTC(2026, 11, 21, 14, 45) - i * 42 * 60 * 1000).toISOString();
  const actorMeta = tpl.actorId != null ? MOCK_USERS_BY_ID[tpl.actorId] : undefined;
  return {
    logId: 500 - i,
    actorId: tpl.actorId,
    actorUsername: actorMeta?.username ?? null,
    actorRole: actorMeta?.role ?? null,
    action: tpl.action,
    targetType: tpl.targetType,
    targetId: tpl.targetType === 'USER' ? (tpl.actorId ?? 0) : 1000 + (48 - i),
    targetUsername: actorMeta?.username ?? null,
    targetRole: actorMeta?.role ?? null,
    ipAddress: tpl.ip,
    description: tpl.desc,
    createdAt: ts,
  };
});

let nextClassId = 20;
let nextSubjectId = 20;
let nextAssignmentId = 300;
let nextAssignmentFileId = 600;
let nextSubmissionId = 2000;
let nextFileId = 9500;
let nextAuditLogId = 501;
const bootTimeMs = Date.now() - mockSystemStatus.uptimeSeconds * 1000;

function delay(ms = 160): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function appendAuditLog(
  actorId: number | null,
  action: string,
  targetType: string | null,
  targetId: number | null,
  description: string,
): void {
  const actorMeta = actorId != null ? MOCK_USERS_BY_ID[actorId] : undefined;
  const targetMeta =
    targetType === 'USER' && targetId != null
      ? MOCK_USERS_BY_ID[targetId]
      : undefined;
  auditLogs = [
    {
      logId: nextAuditLogId++,
      actorId,
      actorUsername: actorMeta?.username ?? null,
      actorRole: actorMeta?.role ?? null,
      action,
      targetType,
      targetId,
      targetUsername: targetMeta?.username ?? actorMeta?.username ?? null,
      targetRole:
        action === 'IMPORT_STUDENTS'
          ? 'STUDENT'
          : (targetMeta?.role ?? actorMeta?.role ?? null),
      ipAddress: '192.168.1.10',
      description,
      createdAt: new Date().toISOString(),
    },
    ...auditLogs,
  ];
}

function readStoredUser(): UserDto | null {
  try {
    const raw = sessionStorage.getItem(SESSION_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as UserDto;
    return parsed && typeof parsed.userId === 'number' ? parsed : null;
  } catch {
    return null;
  }
}

function writeStoredUser(user: UserDto | null): void {
  try {
    if (!user) {
      sessionStorage.removeItem(SESSION_STORAGE_KEY);
    } else {
      sessionStorage.setItem(SESSION_STORAGE_KEY, JSON.stringify(user));
    }
  } catch {
    // Ignore storage quota / privacy mode errors
  }
}

function generateJoinCode(): string {
  const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  let code = '';
  for (let i = 0; i < 8; i++) {
    code += chars[Math.floor(Math.random() * chars.length)];
  }
  return code;
}

async function computeFileSha256Hex(file: File): Promise<string> {
  try {
    if (typeof crypto !== 'undefined' && crypto.subtle) {
      const buffer = await file.arrayBuffer();
      const digest = await crypto.subtle.digest('SHA-256', buffer);
      return Array.from(new Uint8Array(digest))
        .map((b) => b.toString(16).padStart(2, '0'))
        .join('');
    }
  } catch {
    // Fallback below on non-secure HTTP LAN contexts
  }
  const seed = `${file.name}:${file.size}:${file.lastModified}`;
  let h1 = 0xdeadbeef;
  let h2 = 0x41c6ce57;
  for (let i = 0; i < seed.length; i++) {
    const ch = seed.charCodeAt(i);
    h1 = Math.imul(h1 ^ ch, 2654435761);
    h2 = Math.imul(h2 ^ ch, 1597334677);
  }
  const part =
    (h1 >>> 0).toString(16).padStart(8, '0') +
    (h2 >>> 0).toString(16).padStart(8, '0');
  return part.repeat(4).slice(0, 64);
}

export const mockApi = {
  async login(username: string, password: string): Promise<UserDto> {
    await delay(200);
    const normalized = username.trim().toLowerCase();
    const now = Date.now();
    const record = failedAttempts.get(normalized);

    if (record?.lockedUntil && record.lockedUntil > now) {
      const untilIso = new Date(record.lockedUntil).toISOString();
      throw createProblemDetail(
        423,
        'ACCOUNT_LOCKED',
        `Tài khoản bị tạm khóa do đăng nhập sai ${MAX_FAILED_ATTEMPTS} lần liên tiếp. Vui lòng thử lại sau 5 phút.`,
        { lockedUntil: untilIso },
      );
    }

    const match = DEMO_CREDENTIALS.find(
      (c) => c.user.username.toLowerCase() === normalized,
    );
    if (!match || !match.passwords.includes(password)) {
      const nextCount = (record?.count ?? 0) + 1;
      if (nextCount >= MAX_FAILED_ATTEMPTS) {
        const lockedUntil = now + LOCK_DURATION_MS;
        failedAttempts.set(normalized, { count: 0, lockedUntil });
        appendAuditLog(
          match?.user.userId ?? null,
          'LOCK_USER',
          'USER',
          match?.user.userId ?? null,
          `Khóa tạm 5 phút tài khoản ${normalized}`,
        );
        throw createProblemDetail(
          423,
          'ACCOUNT_LOCKED',
          `Đăng nhập sai ${MAX_FAILED_ATTEMPTS} lần liên tiếp. Tài khoản đã bị tạm khóa trong 5 phút.`,
          { lockedUntil: new Date(lockedUntil).toISOString() },
        );
      }
      failedAttempts.set(normalized, { count: nextCount, lockedUntil: null });
      appendAuditLog(
        match?.user.userId ?? null,
        'LOGIN_FAIL',
        'USER',
        match?.user.userId ?? null,
        `Sai mật khẩu (${nextCount}/${MAX_FAILED_ATTEMPTS}) cho ${normalized}`,
      );
      throw createProblemDetail(
        401,
        'INVALID_CREDENTIALS',
        `Sai tên đăng nhập hoặc mật khẩu (${nextCount}/${MAX_FAILED_ATTEMPTS}).`,
      );
    }

    failedAttempts.delete(normalized);
    writeStoredUser(match.user);
    appendAuditLog(
      match.user.userId,
      'LOGIN_OK',
      'USER',
      match.user.userId,
      `Đăng nhập thành công (${match.user.role})`,
    );
    return { ...match.user };
  },

  async loginAsRole(role: Role): Promise<UserDto> {
    await delay(100);
    const user = { ...mockUsers[role] };
    writeStoredUser(user);
    appendAuditLog(user.userId, 'LOGIN_OK', 'USER', user.userId, `Đăng nhập nhanh (${role})`);
    return user;
  },

  async logout(): Promise<void> {
    await delay(80);
    const prev = readStoredUser();
    writeStoredUser(null);
    if (prev) {
      appendAuditLog(prev.userId, 'LOGOUT', 'USER', prev.userId, 'Đăng xuất phiên làm việc');
    }
  },

  async me(): Promise<UserDto> {
    await delay(60);
    const user = readStoredUser();
    if (!user) {
      throw createProblemDetail(
        401,
        'UNAUTHORIZED',
        'Phiên đăng nhập chưa được khởi tạo hoặc đã hết hạn.',
      );
    }
    return user;
  },

  async listSubjects(): Promise<SubjectDto[]> {
    await delay(100);
    return currentSubjects.map((s) => ({ ...s }));
  },

  async listClasses(user: UserDto): Promise<ClassSummaryDto[]> {
    await delay(130);
    if (user.role === 'TEACHER') {
      return currentClasses.filter((c) => c.teacherName === user.fullName);
    }
    return currentClasses.map((c) => ({ ...c }));
  },

  async createClass(
    user: UserDto,
    input: {
      className: string;
      subjectId?: number;
      newSubjectName?: string;
      description?: string;
    },
  ): Promise<ClassSummaryDto> {
    await delay(180);
    if (user.role !== 'TEACHER') {
      throw createProblemDetail(403, 'ACCESS_DENIED', 'Chỉ giảng viên mới được tạo lớp học.');
    }

    const trimmedName = input.className.trim();
    if (!trimmedName) {
      throw createProblemDetail(400, 'VALIDATION_ERROR', 'Tên lớp học không được để trống.');
    }

    let subjectName = '';
    if (input.newSubjectName && input.newSubjectName.trim()) {
      const cleanSubject = input.newSubjectName.trim().replace(/\s+/g, ' ');
      const existing = currentSubjects.find(
        (s) => s.subjectName.toLowerCase() === cleanSubject.toLowerCase(),
      );
      if (existing) {
        subjectName = existing.subjectName;
      } else {
        const createdSubject: SubjectDto = {
          subjectId: ++nextSubjectId,
          subjectName: cleanSubject,
        };
        currentSubjects = [...currentSubjects, createdSubject];
        subjectName = createdSubject.subjectName;
      }
    } else if (input.subjectId) {
      const found = currentSubjects.find((s) => s.subjectId === input.subjectId);
      if (!found) {
        throw createProblemDetail(404, 'SUBJECT_NOT_FOUND', 'Môn học đã chọn không tồn tại.');
      }
      subjectName = found.subjectName;
    } else {
      throw createProblemDetail(
        400,
        'VALIDATION_ERROR',
        'Vui lòng chọn môn học hoặc nhập môn học mới.',
      );
    }

    const created: ClassSummaryDto = {
      classId: ++nextClassId,
      className: trimmedName,
      subjectName,
      teacherName: user.fullName,
      joinCode: generateJoinCode(),
      status: 'ACTIVE',
      memberCount: 0,
    };

    currentClasses = [created, ...currentClasses];
    allJoinableClasses = [created, ...allJoinableClasses];
    membersByClass.set(created.classId, []);
    appendAuditLog(
      user.userId,
      'CREATE_CLASS',
      'CLASS',
      created.classId,
      `Tạo lớp ${created.className} (${created.joinCode})`,
    );
    return { ...created };
  },

  async archiveClass(user: UserDto, classId: number): Promise<ClassSummaryDto> {
    await delay(160);
    if (user.role === 'STUDENT') {
      throw createProblemDetail(403, 'ACCESS_DENIED', 'Sinh viên không có quyền lưu trữ lớp.');
    }
    const found = currentClasses.find((c) => c.classId === classId);
    if (!found) {
      throw createProblemDetail(404, 'CLASS_NOT_FOUND', `Không tìm thấy lớp #${classId}.`);
    }
    const updated: ClassSummaryDto = { ...found, status: 'ARCHIVED' };
    currentClasses = currentClasses.map((c) => (c.classId === classId ? updated : c));
    allJoinableClasses = allJoinableClasses.map((c) => (c.classId === classId ? updated : c));
    appendAuditLog(user.userId, 'ARCHIVE_CLASS', 'CLASS', classId, `Lưu trữ lớp ${updated.className}`);
    return updated;
  },

  async joinClass(user: UserDto, rawJoinCode: string): Promise<ClassSummaryDto> {
    await delay(180);
    if (user.role !== 'STUDENT') {
      throw createProblemDetail(
        403,
        'ACCESS_DENIED',
        'Chỉ sinh viên mới có thể tham gia lớp bằng mã lớp.',
      );
    }
    const code = rawJoinCode.trim().toUpperCase();
    if (!code) {
      throw createProblemDetail(400, 'VALIDATION_ERROR', 'Vui lòng nhập mã tham gia lớp.');
    }

    const found = allJoinableClasses.find((c) => c.joinCode.toUpperCase() === code);
    if (!found) {
      throw createProblemDetail(
        404,
        'CLASS_NOT_FOUND',
        `Không tìm thấy lớp học với mã "${code}". Gợi ý mã mẫu: OS2026C3, NET2026A.`,
      );
    }

    if (found.status === 'ARCHIVED') {
      throw createProblemDetail(
        409,
        'CLASS_ARCHIVED',
        `Lớp "${found.className}" đã lưu trữ và ngừng nhận sinh viên mới.`,
      );
    }

    const alreadyJoined = currentClasses.find((c) => c.classId === found.classId);
    const list = membersByClass.get(found.classId) ?? [];
    const existingMember = list.find((m) => m.studentId === user.userId);
    if (existingMember && existingMember.status === 'REMOVED') {
      existingMember.status = 'ACTIVE';
      existingMember.removedAt = null;
      existingMember.joinedAt = new Date().toISOString();
    } else if (!existingMember) {
      list.unshift({
        studentId: user.userId,
        studentCode: user.studentCode ?? '2380600636',
        fullName: user.fullName,
        email: user.email,
        status: 'ACTIVE',
        joinedAt: new Date().toISOString(),
        removedAt: null,
      });
      membersByClass.set(found.classId, list);
    }

    if (!alreadyJoined) {
      const updated = { ...found, memberCount: found.memberCount + 1 };
      currentClasses = [updated, ...currentClasses];
      appendAuditLog(
        user.userId,
        'JOIN_CLASS',
        'CLASS',
        updated.classId,
        `Tham gia lớp ${updated.className} bằng mã ${code}`,
      );
      return updated;
    }
    return { ...alreadyJoined };
  },

  async listClassMembers(classId: number): Promise<ClassMemberDto[]> {
    await delay(120);
    return (membersByClass.get(classId) ?? []).map((m) => ({ ...m }));
  },

  async removeClassMember(
    user: UserDto,
    classId: number,
    studentId: number,
  ): Promise<void> {
    await delay(160);
    if (user.role !== 'TEACHER') {
      throw createProblemDetail(403, 'ACCESS_DENIED', 'Chỉ giảng viên phụ trách mới có thể loại sinh viên.');
    }
    const list = membersByClass.get(classId);
    const member = list?.find((m) => m.studentId === studentId);
    if (!member) {
      throw createProblemDetail(404, 'MEMBER_NOT_FOUND', 'Không tìm thấy sinh viên trong lớp.');
    }
    member.status = 'REMOVED';
    member.removedAt = new Date().toISOString();
    currentClasses = currentClasses.map((c) =>
      c.classId === classId ? { ...c, memberCount: Math.max(0, c.memberCount - 1) } : c,
    );
    appendAuditLog(
      user.userId,
      'REMOVE_MEMBER',
      'CLASS',
      classId,
      `Loại sinh viên #${studentId} khỏi lớp #${classId} (Status=REMOVED)`,
    );
  },

  async listAssignmentsByClass(classId: number): Promise<AssignmentDetailDto[]> {
    await delay(130);
    return currentAssignments
      .filter((a) => a.classId === classId)
      .map((a) => ({ ...a, files: [...a.files], allowedExtensions: [...a.allowedExtensions] }));
  },

  async getAssignmentDetail(assignmentId: number): Promise<AssignmentDetailDto> {
    await delay(120);
    const found = currentAssignments.find((a) => a.assignmentId === assignmentId);
    if (!found) {
      throw createProblemDetail(404, 'ASSIGNMENT_NOT_FOUND', `Không tìm thấy bài tập #${assignmentId}.`);
    }
    return { ...found, files: [...found.files], allowedExtensions: [...found.allowedExtensions] };
  },

  async createAssignment(
    user: UserDto,
    classId: number,
    payload: {
      title: string;
      description: string;
      dueAt: string;
      lateUntil: string | null;
      allowedExtensions: string[];
    },
  ): Promise<AssignmentDetailDto> {
    await delay(180);
    if (user.role !== 'TEACHER') {
      throw createProblemDetail(403, 'ACCESS_DENIED', 'Chỉ giảng viên được tạo bài tập.');
    }
    const cls = currentClasses.find((c) => c.classId === classId);
    if (!cls) {
      throw createProblemDetail(404, 'CLASS_NOT_FOUND', `Không tìm thấy lớp #${classId}.`);
    }
    if (cls.status === 'ARCHIVED') {
      throw createProblemDetail(409, 'CLASS_ARCHIVED', 'Lớp đã lưu trữ, không thể tạo bài tập mới.');
    }
    const created: AssignmentDetailDto = {
      assignmentId: ++nextAssignmentId,
      classId,
      className: cls.className,
      title: payload.title.trim(),
      description: payload.description.trim(),
      status: 'DRAFT',
      isLocked: false,
      dueAt: payload.dueAt,
      lateUntil: payload.lateUntil,
      allowedExtensions: [...payload.allowedExtensions],
      files: [],
    };
    currentAssignments = [created, ...currentAssignments];
    appendAuditLog(user.userId, 'CREATE_ASSIGNMENT', 'ASSIGNMENT', created.assignmentId, `Tạo bài tập ${created.title}`);
    return { ...created };
  },

  async updateAssignment(
    user: UserDto,
    assignmentId: number,
    payload: {
      title: string;
      description: string;
      dueAt: string;
      lateUntil: string | null;
      allowedExtensions: string[];
    },
  ): Promise<AssignmentDetailDto> {
    await delay(180);
    if (user.role !== 'TEACHER') {
      throw createProblemDetail(403, 'ACCESS_DENIED', 'Chỉ giảng viên được sửa bài tập.');
    }
    const existing = currentAssignments.find((a) => a.assignmentId === assignmentId);
    if (!existing) {
      throw createProblemDetail(404, 'ASSIGNMENT_NOT_FOUND', `Không tìm thấy bài tập #${assignmentId}.`);
    }
    const updated: AssignmentDetailDto = {
      ...existing,
      title: payload.title.trim(),
      description: payload.description.trim(),
      dueAt: payload.dueAt,
      lateUntil: payload.lateUntil,
      allowedExtensions: [...payload.allowedExtensions],
    };
    currentAssignments = currentAssignments.map((a) =>
      a.assignmentId === assignmentId ? updated : a,
    );
    return { ...updated };
  },

  async publishAssignment(user: UserDto, assignmentId: number): Promise<AssignmentDetailDto> {
    await delay(160);
    const existing = currentAssignments.find((a) => a.assignmentId === assignmentId);
    if (!existing) {
      throw createProblemDetail(404, 'ASSIGNMENT_NOT_FOUND', `Không tìm thấy bài tập #${assignmentId}.`);
    }
    if (Date.parse(existing.dueAt) <= Date.now()) {
      throw createProblemDetail(
        400,
        'DUE_AT_MUST_BE_FUTURE',
        'Không thể công bố bài tập khi hạn nộp (dueAt) đã ở quá khứ.',
      );
    }
    const updated: AssignmentDetailDto = { ...existing, status: 'PUBLISHED' };
    currentAssignments = currentAssignments.map((a) =>
      a.assignmentId === assignmentId ? updated : a,
    );
    appendAuditLog(user.userId, 'PUBLISH_ASSIGNMENT', 'ASSIGNMENT', assignmentId, `Công bố bài tập ${updated.title}`);
    return { ...updated };
  },

  async lockAssignment(
    user: UserDto,
    assignmentId: number,
    locked: boolean,
  ): Promise<AssignmentDetailDto> {
    await delay(140);
    const existing = currentAssignments.find((a) => a.assignmentId === assignmentId);
    if (!existing) {
      throw createProblemDetail(404, 'ASSIGNMENT_NOT_FOUND', `Không tìm thấy bài tập #${assignmentId}.`);
    }
    const updated: AssignmentDetailDto = { ...existing, isLocked: locked };
    currentAssignments = currentAssignments.map((a) =>
      a.assignmentId === assignmentId ? updated : a,
    );
    appendAuditLog(
      user.userId,
      locked ? 'LOCK_ASSIGNMENT' : 'UNLOCK_ASSIGNMENT',
      'ASSIGNMENT',
      assignmentId,
      locked ? `Khóa nhận bài #${assignmentId}` : `Mở khóa nhận bài #${assignmentId}`,
    );
    return { ...updated };
  },

  async archiveAssignment(user: UserDto, assignmentId: number): Promise<AssignmentDetailDto> {
    await delay(140);
    const existing = currentAssignments.find((a) => a.assignmentId === assignmentId);
    if (!existing) {
      throw createProblemDetail(404, 'ASSIGNMENT_NOT_FOUND', `Không tìm thấy bài tập #${assignmentId}.`);
    }
    const updated: AssignmentDetailDto = { ...existing, status: 'ARCHIVED' };
    currentAssignments = currentAssignments.map((a) =>
      a.assignmentId === assignmentId ? updated : a,
    );
    appendAuditLog(user.userId, 'ARCHIVE_ASSIGNMENT', 'ASSIGNMENT', assignmentId, `Lưu trữ bài tập #${assignmentId}`);
    return { ...updated };
  },

  async uploadAssignmentFiles(
    assignmentId: number,
    files: File[],
    onProgress?: (percent: number) => void,
  ): Promise<AssignmentFileDto[]> {
    const existing = currentAssignments.find((a) => a.assignmentId === assignmentId);
    if (!existing) {
      throw createProblemDetail(404, 'ASSIGNMENT_NOT_FOUND', `Không tìm thấy bài tập #${assignmentId}.`);
    }
    for (const pct of [25, 60, 100]) {
      onProgress?.(pct);
      await delay(70);
    }
    const uploaded: AssignmentFileDto[] = await Promise.all(
      files.map(async (f) => ({
        fileId: ++nextAssignmentFileId,
        originalName: f.name,
        sizeBytes: f.size,
        sha256: await computeFileSha256Hex(f),
        downloadUrl: '#',
      })),
    );
    existing.files = [...existing.files, ...uploaded];
    return uploaded;
  },

  async deleteAssignmentFile(assignmentId: number, fileId: number): Promise<void> {
    await delay(120);
    const existing = currentAssignments.find((a) => a.assignmentId === assignmentId);
    if (!existing) {
      throw createProblemDetail(404, 'ASSIGNMENT_NOT_FOUND', `Không tìm thấy bài tập #${assignmentId}.`);
    }
    existing.files = existing.files.filter((f) => f.fileId !== fileId);
  },

  async listSubmissions(assignmentId: number): Promise<SubmissionDto[]> {
    await delay(120);
    const items = submissionsByAssignment.get(assignmentId) ?? [];
    return [...items]
      .map((s) => ({ ...s, assignmentId }))
      .sort((a, b) => b.attemptNo - a.attemptNo);
  },

  async listMySubmissions(): Promise<SubmissionDto[]> {
    await delay(100);
    const latestPerAssignment: SubmissionDto[] = [];
    for (const [assignmentId, list] of submissionsByAssignment.entries()) {
      if (list.length === 0) continue;
      const latest = [...list].sort((a, b) => b.attemptNo - a.attemptNo)[0];
      latestPerAssignment.push({ ...latest, assignmentId });
    }
    return latestPerAssignment;
  },

  async submitAssignment(
    assignmentId: number,
    files: File[],
    clientRequestId: string,
    onProgress?: (percent: number) => void,
  ): Promise<SubmissionDto> {
    const assignment = currentAssignments.find((a) => a.assignmentId === assignmentId);
    if (!assignment) {
      throw createProblemDetail(404, 'ASSIGNMENT_NOT_FOUND', 'Bài tập không tồn tại.');
    }
    if (assignment.isLocked) {
      throw createProblemDetail(423, 'ASSIGNMENT_LOCKED', 'Bài tập đã bị giảng viên khóa nhận bài.');
    }

    const existing = requestIdIndex.get(clientRequestId);
    if (existing) {
      if (existing.assignmentId !== assignmentId) {
        throw createProblemDetail(
          409,
          'DUPLICATE_CLIENT_REQUEST_ID',
          'ClientRequestId đã được sử dụng cho một bài tập khác.',
        );
      }
      onProgress?.(100);
      return existing.submission;
    }

    for (const pct of [15, 38, 65, 88, 100]) {
      onProgress?.(pct);
      await delay(80);
    }

    const prev = submissionsByAssignment.get(assignmentId) ?? [];
    const nextAttemptNo = prev.reduce((max, s) => Math.max(max, s.attemptNo), 0) + 1;
    const nowIso = new Date().toISOString();
    const isLate = Date.parse(nowIso) > Date.parse(assignment.dueAt);

    const savedFiles = await Promise.all(
      files.map(async (f) => ({
        fileId: ++nextFileId,
        originalName: f.name,
        sizeBytes: f.size,
        sha256: await computeFileSha256Hex(f),
        downloadUrl: '#',
      })),
    );

    const submission: SubmissionDto = {
      submissionId: ++nextSubmissionId,
      attemptNo: nextAttemptNo,
      submittedAt: nowIso,
      dueAtSnapshot: assignment.dueAt,
      isLate,
      clientRequestId,
      files: savedFiles,
      grade: null,
    };

    submissionsByAssignment.set(assignmentId, [submission, ...prev]);
    requestIdIndex.set(clientRequestId, { assignmentId, submission });
    appendAuditLog(
      3,
      'SUBMIT',
      'SUBMISSION',
      submission.submissionId,
      `AttemptNo=${submission.attemptNo}, files=${savedFiles.length}`,
    );
    return submission;
  },

  async getSystemStatus(user: UserDto): Promise<SystemStatusDto> {
    await delay(120);
    if (user.role !== 'ADMIN') {
      throw createProblemDetail(403, 'ACCESS_DENIED', 'Chỉ quản trị viên được xem trạng thái máy chủ.');
    }
    return {
      ...mockSystemStatus,
      uptimeSeconds: Math.max(0, Math.floor((Date.now() - bootTimeMs) / 1000)),
      serverTime: new Date().toISOString(),
    };
  },

  async listAuditLogs(
    user: UserDto,
    params: {
      page?: number;
      size?: number;
      action?: string;
      from?: string;
      to?: string;
    },
  ): Promise<AuditLogPageDto> {
    await delay(140);
    if (user.role !== 'ADMIN') {
      throw createProblemDetail(403, 'ACCESS_DENIED', 'Chỉ quản trị viên được xem nhật ký AuditLogs.');
    }
    const page = Math.max(0, params.page ?? 0);
    const size = Math.max(1, params.size ?? 15);
    const filtered = auditLogs.filter((log) => {
      if (params.action && log.action !== params.action) return false;
      const day = log.createdAt.slice(0, 10);
      if (params.from && day < params.from) return false;
      if (params.to && day > params.to) return false;
      return true;
    });
    const totalElements = filtered.length;
    const totalPages = Math.max(1, Math.ceil(totalElements / size));
    const start = page * size;
    return {
      content: filtered.slice(start, start + size),
      totalElements,
      totalPages,
    };
  },

  async listAdminUsers() {
    await delay(100);
    return DEMO_CREDENTIALS.map((c) => {
      const state = failedAttempts.get(c.user.username.toLowerCase());
      const tempLocked = Boolean(state?.lockedUntil && state.lockedUntil > Date.now());
      const inactive = (c.user as UserDto & { inactive?: boolean }).inactive === true;
      return {
        userId: c.user.userId,
        username: c.user.username,
        fullName: c.user.fullName,
        role: c.user.role,
        studentCode: c.user.studentCode,
        email: c.user.email,
        active: !inactive,
        locked: inactive || tempLocked,
      };
    });
  },

  async createAdminUser(payload: {
    role: 'TEACHER' | 'STUDENT';
    fullName: string;
    username?: string;
    studentCode?: string;
    email?: string;
    password?: string;
    classId?: number | null;
  }) {
    await delay(140);
    const fullName = payload.fullName.trim();
    const isStudent = payload.role === 'STUDENT';
    const studentCode = isStudent ? (payload.studentCode || payload.username || '').trim() : null;
    const username = (isStudent ? payload.username?.trim() || studentCode || '' : payload.username?.trim() || '');
    if (!fullName || !username) {
      throw createProblemDetail(400, 'VALIDATION_ERROR', 'Vui lòng điền đầy đủ họ tên và tên đăng nhập.');
    }
    if (DEMO_CREDENTIALS.some((c) => c.user.username.toLowerCase() === username.toLowerCase())) {
      throw createProblemDetail(409, 'USERNAME_EXISTS', `Tên đăng nhập '${username}' đã tồn tại.`);
    }
    const initialPassword =
      payload.password?.trim() || (isStudent && studentCode ? studentCode : 'Demo@123');
    const nextId = DEMO_CREDENTIALS.reduce((m, c) => Math.max(m, c.user.userId), 0) + 1;
    const newUser: UserDto = {
      userId: nextId,
      username,
      fullName,
      role: payload.role,
      studentCode,
      email: payload.email?.trim() || null,
      mustChangePassword: false,
    };
    DEMO_CREDENTIALS.push({ user: newUser, passwords: [initialPassword] });
    return {
      user: {
        ...newUser,
        active: true,
        locked: false,
      },
      initialPassword,
      enrolledToClass: Boolean(isStudent && payload.classId),
    };
  },

  async importAdminStudents(rawText: string, classId: number | null) {
    await delay(180);
    const lines = rawText
      .split(/\r?\n/)
      .map((l) => l.trim())
      .filter(Boolean);
    const createdStudents = [];
    let existingCount = 0;
    for (const line of lines) {
      const parts = line.includes('\t')
        ? line.split(/\t+/)
        : line.includes(',')
          ? line.split(',')
          : line.split(/\s+/);
      if (parts.length < 2) continue;
      const code = parts[0].trim();
      const fullName = parts.slice(1).join(' ').trim();
      if (!/^\d{4,20}$/.test(code) || !fullName) continue;
      if (DEMO_CREDENTIALS.some((c) => c.user.username === code)) {
        existingCount++;
        continue;
      }
      const nextId = DEMO_CREDENTIALS.reduce((m, c) => Math.max(m, c.user.userId), 0) + 1;
      const u: UserDto = {
        userId: nextId,
        username: code,
        fullName,
        role: 'STUDENT',
        studentCode: code,
        email: null,
        mustChangePassword: false,
      };
      DEMO_CREDENTIALS.push({ user: u, passwords: [code] });
      createdStudents.push({ ...u, active: true, locked: false });
    }
    return {
      totalParsed: createdStudents.length + existingCount,
      createdCount: createdStudents.length,
      existingCount,
      enrolledToClassCount: classId ? createdStudents.length + existingCount : 0,
      invalidLines: [] as string[],
      createdStudents,
    };
  },

  async updateAdminUserStatus(userId: number, active: boolean) {
    await delay(120);
    const found = DEMO_CREDENTIALS.find((c) => c.user.userId === userId);
    if (!found) {
      throw createProblemDetail(404, 'USER_NOT_FOUND', 'Không tìm thấy tài khoản.');
    }
    (found.user as UserDto & { inactive?: boolean }).inactive = !active;
    if (active) {
      failedAttempts.delete(found.user.username.toLowerCase());
    }
    return {
      userId: found.user.userId,
      username: found.user.username,
      fullName: found.user.fullName,
      role: found.user.role,
      studentCode: found.user.studentCode,
      email: found.user.email,
      active,
      locked: !active,
    };
  },

  async resetAdminUserPassword(userId: number, newPassword?: string) {
    await delay(120);
    const found = DEMO_CREDENTIALS.find((c) => c.user.userId === userId);
    if (!found) {
      throw createProblemDetail(404, 'USER_NOT_FOUND', 'Không tìm thấy tài khoản.');
    }
    const effective =
      newPassword?.trim() ||
      (found.user.role === 'STUDENT' && found.user.studentCode
        ? found.user.studentCode
        : 'Demo@123');
    found.passwords = [effective];
    failedAttempts.delete(found.user.username.toLowerCase());
    return {
      user: {
        userId: found.user.userId,
        username: found.user.username,
        fullName: found.user.fullName,
        role: found.user.role,
        studentCode: found.user.studentCode,
        email: found.user.email,
        active: true,
        locked: false,
      },
      newPassword: effective,
    };
  },
};
