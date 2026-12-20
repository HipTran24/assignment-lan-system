/**
 * Mock data khop 100% docs/API_CONTRACT.md.
 * Tien va Bao dung khi VITE_USE_MOCK=true de lam doc lap khong cho Backend/DB.
 */
export type Role = 'ADMIN' | 'TEACHER' | 'STUDENT';

export interface UserDto {
  userId: number;
  username: string;
  fullName: string;
  role: Role;
  studentCode: string | null;
  email: string | null;
}

export interface ClassSummaryDto {
  classId: number;
  className: string;
  subjectName: string;
  teacherName: string;
  joinCode: string;
  status: 'ACTIVE' | 'ARCHIVED';
  memberCount: number;
}

export interface AssignmentFileDto {
  fileId: number;
  originalName: string;
  sizeBytes: number;
  sha256: string;
  downloadUrl: string;
}

export interface AssignmentDetailDto {
  assignmentId: number;
  classId: number;
  className: string;
  title: string;
  description: string;
  status: 'DRAFT' | 'PUBLISHED' | 'ARCHIVED';
  isLocked: boolean;
  dueAt: string;
  lateUntil: string | null;
  allowedExtensions: string[];
  files: AssignmentFileDto[];
}

export interface SubmissionFileDto {
  fileId: number;
  originalName: string;
  sizeBytes: number;
  sha256: string;
  downloadUrl: string;
}

export interface GradeDto {
  score: number;
  feedback: string | null;
  status: 'DRAFT' | 'PUBLISHED';
  publishedAt: string | null;
}

export interface SubmissionDto {
  submissionId: number;
  attemptNo: number;
  submittedAt: string;
  dueAtSnapshot: string;
  isLate: boolean;
  clientRequestId: string;
  files: SubmissionFileDto[];
  grade: GradeDto | null;
}

export const mockUsers: Record<Role, UserDto> = {
  ADMIN: {
    userId: 1,
    username: 'admin',
    fullName: 'Quản trị hệ thống',
    role: 'ADMIN',
    studentCode: null,
    email: null,
  },
  TEACHER: {
    userId: 2,
    username: 'gv.nguyen',
    fullName: 'ThS. Nguyễn Minh Quang',
    role: 'TEACHER',
    studentCode: null,
    email: 'quang.nm@example.edu.vn',
  },
  STUDENT: {
    userId: 3,
    username: 'sv220001',
    fullName: 'Trần Thanh Hiệp',
    role: 'STUDENT',
    studentCode: '220001',
    email: 'hiep.220001@example.edu.vn',
  },
};

export const mockClasses: ClassSummaryDto[] = [
  {
    classId: 10,
    className: 'Lập trình Mạng máy tính - N01',
    subjectName: 'Lập trình Mạng máy tính',
    teacherName: 'ThS. Nguyễn Minh Quang',
    joinCode: 'NET2026A',
    status: 'ACTIVE',
    memberCount: 40,
  },
];

export const mockAssignmentDetail: AssignmentDetailDto = {
  assignmentId: 101,
  classId: 10,
  className: 'Lập trình Mạng máy tính - N01',
  title: 'Bài thực hành 03 — Lập trình Socket UDP/TCP & HTTP/1.1',
  description:
    'Xây dựng chương trình Client–Server chạy trong mạng LAN hỗ trợ dò tìm máy chủ bằng UDP Broadcast và tải/nộp tệp qua HTTP/1.1 Keep-Alive. Nộp báo cáo PDF kèm mã nguồn (tổng dung lượng ≤ 50 MiB, tối đa 5 tệp).',
  status: 'PUBLISHED',
  isLocked: false,
  dueAt: '2026-12-22T12:00:00Z',
  lateUntil: '2026-12-22T16:00:00Z',
  allowedExtensions: ['pdf', 'zip', 'java', 'md'],
  files: [
    {
      fileId: 501,
      originalName: 'De_bai_TH03_Socket_HTTP.pdf',
      sizeBytes: 428_512,
      sha256: 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855',
      downloadUrl: '/api/v1/assignment-files/501/download',
    },
    {
      fileId: 502,
      originalName: 'Huong_dan_NetworkProbeCli.md',
      sizeBytes: 12_480,
      sha256: '9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08',
      downloadUrl: '/api/v1/assignment-files/502/download',
    },
  ],
};

export const mockSubmissions: SubmissionDto[] = [
  {
    submissionId: 1002,
    attemptNo: 2,
    submittedAt: '2026-12-21T08:15:24Z',
    dueAtSnapshot: '2026-12-22T12:00:00Z',
    isLate: false,
    clientRequestId: '550e8400-e29b-41d4-a716-446655440002',
    files: [
      {
        fileId: 9003,
        originalName: '220001_BaoCao_TH03_v2.pdf',
        sizeBytes: 2_845_120,
        sha256: '2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824',
        downloadUrl: '/api/v1/submission-files/9003/download',
      },
      {
        fileId: 9004,
        originalName: '220001_src_TH03.zip',
        sizeBytes: 540_211,
        sha256: '486ea46224d1bb4fb680f34f7c9ad96a8f24ec88be73ea8e5a6c65260e9cb8a7',
        downloadUrl: '/api/v1/submission-files/9004/download',
      },
    ],
    grade: {
      score: 9.25,
      feedback: 'Cài đặt UDP Broadcast retry/backoff rõ ràng, code sạch.',
      status: 'PUBLISHED',
      publishedAt: '2026-12-21T15:00:00Z',
    },
  },
  {
    submissionId: 1001,
    attemptNo: 1,
    submittedAt: '2026-12-21T04:02:11Z',
    dueAtSnapshot: '2026-12-22T12:00:00Z',
    isLate: false,
    clientRequestId: '550e8400-e29b-41d4-a716-446655440001',
    files: [
      {
        fileId: 9001,
        originalName: '220001_BaoCao_TH03_v1.pdf',
        sizeBytes: 2_110_400,
        sha256: 'b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9',
        downloadUrl: '/api/v1/submission-files/9001/download',
      },
    ],
    grade: null,
  },
];

export const mockSystemStatus = {
  lanIp: '192.168.1.10',
  httpPort: 8080,
  discoveryUdpPort: 8081,
  dbPortExposedToLan: false,
  usableDiskBytes: 85_899_345_920,
  uptimeSeconds: 4320,
  serverTime: new Date().toISOString(),
};
