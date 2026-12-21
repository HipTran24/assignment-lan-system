import {
  mockAssignments,
  mockClasses,
  mockJoinableClasses,
  mockSubjects,
  mockSubmissions,
  mockSystemStatus,
  mockUsers,
  type AssignmentDetailDto,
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
  { user: mockUsers.ADMIN, passwords: ['Admin@123', 'admin123', '123456'] },
  { user: mockUsers.TEACHER, passwords: ['Teacher@123', 'teacher123', '123456'] },
  { user: mockUsers.STUDENT, passwords: ['Student@123', 'student123', '123456'] },
];

const failedAttempts = new Map<string, { count: number; lockedUntil: number | null }>();

// Mutable in-memory mock state for interactive Phase 1 flow
let currentClasses: ClassSummaryDto[] = mockClasses.map((c) => ({ ...c }));
let allJoinableClasses: ClassSummaryDto[] = mockJoinableClasses.map((c) => ({ ...c }));
let currentSubjects: SubjectDto[] = mockSubjects.map((s) => ({ ...s }));
const currentAssignments: AssignmentDetailDto[] = mockAssignments.map((a) => ({
  ...a,
  files: a.files.map((f) => ({ ...f })),
  allowedExtensions: [...a.allowedExtensions],
}));
const submissionsByAssignment = new Map<number, SubmissionDto[]>([
  [101, mockSubmissions.map((s) => ({ ...s, files: s.files.map((f) => ({ ...f })) }))],
]);
const requestIdIndex = new Map<string, { assignmentId: number; submission: SubmissionDto }>([
  ...mockSubmissions.map(
    (s) => [s.clientRequestId, { assignmentId: 101, submission: s }] as const,
  ),
]);

let nextClassId = 20;
let nextSubjectId = 20;
let nextSubmissionId = 2000;
let nextFileId = 9500;
const bootTimeMs = Date.now() - mockSystemStatus.uptimeSeconds * 1000;

function delay(ms = 180): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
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
  // Deterministic 64-hex mock digest when crypto.subtle is unavailable
  const seed = `${file.name}:${file.size}:${file.lastModified}`;
  let h1 = 0xdeadbeef;
  let h2 = 0x41c6ce57;
  for (let i = 0; i < seed.length; i++) {
    const ch = seed.charCodeAt(i);
    h1 = Math.imul(h1 ^ ch, 2654435761);
    h2 = Math.imul(h2 ^ ch, 1597334677);
  }
  const part = ((h1 >>> 0).toString(16).padStart(8, '0') + (h2 >>> 0).toString(16).padStart(8, '0'));
  return part.repeat(4).slice(0, 64);
}

export const mockApi = {
  async login(username: string, password: string): Promise<UserDto> {
    await delay(220);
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
        throw createProblemDetail(
          423,
          'ACCOUNT_LOCKED',
          `Đăng nhập sai ${MAX_FAILED_ATTEMPTS} lần liên tiếp. Tài khoản đã bị tạm khóa trong 5 phút.`,
          { lockedUntil: new Date(lockedUntil).toISOString() },
        );
      }
      failedAttempts.set(normalized, { count: nextCount, lockedUntil: null });
      throw createProblemDetail(
        401,
        'INVALID_CREDENTIALS',
        `Sai tên đăng nhập hoặc mật khẩu (${nextCount}/${MAX_FAILED_ATTEMPTS}).`,
      );
    }

    failedAttempts.delete(normalized);
    writeStoredUser(match.user);
    return { ...match.user };
  },

  async loginAsRole(role: Role): Promise<UserDto> {
    await delay(120);
    const user = { ...mockUsers[role] };
    writeStoredUser(user);
    return user;
  },

  async logout(): Promise<void> {
    await delay(100);
    writeStoredUser(null);
  },

  async me(): Promise<UserDto> {
    await delay(80);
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
    await delay(150);
    if (user.role === 'TEACHER') {
      return currentClasses.filter((c) => c.teacherName === user.fullName);
    }
    return currentClasses.map((c) => ({ ...c }));
  },

  async createClass(
    user: UserDto,
    input: { className: string; subjectId?: number; newSubjectName?: string; description?: string },
  ): Promise<ClassSummaryDto> {
    await delay(200);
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
      throw createProblemDetail(400, 'VALIDATION_ERROR', 'Vui lòng chọn môn học hoặc nhập môn học mới.');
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
    return { ...created };
  },

  async joinClass(user: UserDto, rawJoinCode: string): Promise<ClassSummaryDto> {
    await delay(200);
    if (user.role !== 'STUDENT') {
      throw createProblemDetail(403, 'ACCESS_DENIED', 'Chỉ sinh viên mới có thể tham gia lớp bằng mã lớp.');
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
    if (!alreadyJoined) {
      const updated = { ...found, memberCount: found.memberCount + 1 };
      currentClasses = [updated, ...currentClasses];
      return updated;
    }
    return { ...alreadyJoined };
  },

  async listAssignmentsByClass(classId: number): Promise<AssignmentDetailDto[]> {
    await delay(140);
    return currentAssignments.filter((a) => a.classId === classId);
  },

  async getAssignmentDetail(assignmentId: number): Promise<AssignmentDetailDto> {
    await delay(140);
    const found = currentAssignments.find((a) => a.assignmentId === assignmentId);
    if (!found) {
      throw createProblemDetail(404, 'ASSIGNMENT_NOT_FOUND', `Không tìm thấy bài tập #${assignmentId}.`);
    }
    return { ...found };
  },

  async listSubmissions(assignmentId: number): Promise<SubmissionDto[]> {
    await delay(120);
    const items = submissionsByAssignment.get(assignmentId) ?? [];
    return [...items].sort((a, b) => b.attemptNo - a.attemptNo);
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

    // Kiem tra idempotency theo ClientRequestId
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

    // Mo phong tien trinh stream upload
    for (const pct of [15, 38, 65, 88, 100]) {
      onProgress?.(pct);
      await delay(90);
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
    return submission;
  },

  async getSystemStatus(user: UserDto): Promise<SystemStatusDto> {
    await delay(140);
    if (user.role !== 'ADMIN') {
      throw createProblemDetail(403, 'ACCESS_DENIED', 'Chỉ quản trị viên được xem trạng thái máy chủ.');
    }
    return {
      ...mockSystemStatus,
      uptimeSeconds: Math.max(0, Math.floor((Date.now() - bootTimeMs) / 1000)),
      serverTime: new Date().toISOString(),
    };
  },
};
