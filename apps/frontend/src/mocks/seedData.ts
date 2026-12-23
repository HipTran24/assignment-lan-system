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
  mustChangePassword?: boolean;
}

export interface SubjectDto {
  subjectId: number;
  subjectName: string;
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
  assignmentId?: number;
  attemptNo: number;
  submittedAt: string;
  dueAtSnapshot: string;
  isLate: boolean;
  clientRequestId: string;
  files: SubmissionFileDto[];
  grade: GradeDto | null;
}

export interface SystemStatusDto {
  lanIp: string;
  httpPort: number;
  discoveryUdpPort: number;
  dbPortExposedToLan: boolean;
  usableDiskBytes: number;
  uptimeSeconds: number;
  serverTime: string;
}

export interface ClassMemberDto {
  studentId: number;
  studentCode: string;
  fullName: string;
  email: string | null;
  status: 'ACTIVE' | 'REMOVED';
  joinedAt?: string;
  removedAt?: string | null;
}

export interface AuditLogDto {
  logId: number;
  actorId: number | null;
  actorUsername?: string | null;
  actorRole?: string | null;
  action: string;
  targetType: string | null;
  targetId: number | null;
  targetUsername?: string | null;
  targetRole?: string | null;
  ipAddress: string | null;
  description: string | null;
  createdAt: string;
}

export interface AuditLogPageDto {
  content: AuditLogDto[];
  totalElements: number;
  totalPages: number;
}

export interface ClassStudentSeed {
  studentCode: string;
  fullName: string;
}

export const REAL_CLASS_STUDENTS: ReadonlyArray<ClassStudentSeed> = [
  { studentCode: '2380600016', fullName: 'Nguyễn Tấn An' },
  { studentCode: '2380600176', fullName: 'Trần Gia Bảo' },
  { studentCode: '2380600253', fullName: 'Nguyễn Chí Cường' },
  { studentCode: '2380600260', fullName: 'Nguyễn Vĩnh Cường' },
  { studentCode: '2380600274', fullName: 'Nguyễn Thành Danh' },
  { studentCode: '2380600275', fullName: 'Nguyễn Thành Danh' },
  { studentCode: '2380600326', fullName: 'Đặng Nguyễn Anh Duy' },
  { studentCode: '2380600369', fullName: 'Nguyễn Vũ Duy' },
  { studentCode: '2380600636', fullName: 'Trần Thanh Hiệp' },
  { studentCode: '2380600707', fullName: 'Đinh Vy Hoàng' },
  { studentCode: '2380600886', fullName: 'Trần Đức Huy' },
  { studentCode: '2280600871', fullName: 'Bùi Bảo Hân' },
  { studentCode: '2380600776', fullName: 'Nguyễn Quốc Hùng' },
  { studentCode: '2380601073', fullName: 'Nguyễn Võ Lê Khoa' },
  { studentCode: '2280601539', fullName: 'Phạm Đăng Khoa' },
  { studentCode: '2380601178', fullName: 'Nguyễn Đại Kỳ' },
  { studentCode: '2380601183', fullName: 'Nguyễn Viết Lãm' },
  { studentCode: '2380601292', fullName: 'Trần Ngọc Lợi' },
  { studentCode: '2380601350', fullName: 'Nguyễn Bảo Minh' },
  { studentCode: '2380601356', fullName: 'Nguyễn Lê Minh' },
  { studentCode: '2380601404', fullName: 'Nguyễn Thành Nhất Nam' },
  { studentCode: '2380601416', fullName: 'Vũ Đức Nam' },
  { studentCode: '2380601459', fullName: 'Võ Trọng Nghĩa' },
  { studentCode: '2380613429', fullName: 'Hoàng Minh Nhật' },
  { studentCode: '2280602289', fullName: 'Huỳnh Lâm Phát' },
  { studentCode: '2380601638', fullName: 'Nguyễn Tiến Phát' },
  { studentCode: '2380602158', fullName: 'Nguyễn Đức Thuần' },
  { studentCode: '2380602069', fullName: 'Giang Quốc Thăng' },
  { studentCode: '2380602202', fullName: 'Tô Trần Thức' },
  { studentCode: '2380602211', fullName: 'Dương Thị Kiều Tiên' },
  { studentCode: '2380602223', fullName: 'Lê Hoàng Minh Tiến' },
  { studentCode: '2380602491', fullName: 'Trần Võ Ngân Tuyền' },
  { studentCode: '2380602434', fullName: 'Châu Tuấn' },
  { studentCode: '2380614241', fullName: 'Phan Quốc Tuấn' },
  { studentCode: '2380614638', fullName: 'Vũ Việt Tân' },
  { studentCode: '2380602520', fullName: 'Lê Huỳnh Khánh Vi' },
  { studentCode: '2380602562', fullName: 'Phạm Quang Vinh' },
  { studentCode: '2380602539', fullName: 'Nguyễn Quốc Việt' },
  { studentCode: '2380614554', fullName: 'Đoàn Thị Ngọc Vân' },
  { studentCode: '2380614659', fullName: 'Huỳnh Thanh Văn' },
  { studentCode: '2380600402', fullName: 'Đỗ Đức Đại' },
  { studentCode: '2380600423', fullName: 'Huỳnh Ngọc Đạt' },
];

export const mockUsers: Record<Role, UserDto> = {
  ADMIN: {
    userId: 1,
    username: 'admin',
    fullName: 'Quản trị hệ thống',
    role: 'ADMIN',
    studentCode: null,
    email: null,
    mustChangePassword: false,
  },
  TEACHER: {
    userId: 2,
    username: 'gv.nguyen',
    fullName: 'ThS. Nguyễn Minh Quang',
    role: 'TEACHER',
    studentCode: null,
    email: 'quang.nm@example.edu.vn',
    mustChangePassword: false,
  },
  STUDENT: {
    userId: 11,
    username: '2380600636',
    fullName: 'Trần Thanh Hiệp',
    role: 'STUDENT',
    studentCode: '2380600636',
    email: null,
    mustChangePassword: false,
  },
};

export const mockSubjects: SubjectDto[] = [
  'Lập trình mạng máy tính',
  'Thực hành lập trình mạng máy tính',
  'Lập trình trên thiết bị di động',
  'Đồ án chuyên ngành Công nghệ thông tin',
  'Cơ sở dữ liệu nâng cao',
  'Quản lý dự án công nghệ thông tin',
  'Công nghệ phần mềm',
  'Lập trình Web',
  'Thực hành lập trình Web',
  'Phân tích thiết kế hệ thống',
  'Thực hành phân tích thiết kế hệ thống',
  'Thực hành phân tích thiết kế theo hướng đối tượng',
  'Đồ án cơ sở công nghệ thông tin',
  'Bảo mật thông tin',
  'Thực hành bảo mật thông tin',
  'Thực hành bảo mật thông tin nâng cao',
  'Thực hành phát triển phần mềm mã nguồn mở',
  'Trí tuệ nhân tạo',
  'Lập trình trên môi trường Windows',
  'Thực hành lập trình trên môi trường Windows',
  'Phân tích và quản trị cơ sở dữ liệu',
  'Thực hành quản trị cơ sở dữ liệu',
  'Kinh tế chính trị Mác - Lênin',
  'Chủ nghĩa xã hội khoa học',
  'Bóng chuyền 3',
].map((subjectName, index) => ({ subjectId: index + 1, subjectName }));

export const mockClasses: ClassSummaryDto[] = [
  {
    classId: 10,
    className: 'Lập trình Mạng máy tính - N01',
    subjectName: 'Lập trình Mạng máy tính',
    teacherName: 'ThS. Nguyễn Minh Quang',
    joinCode: 'NET2026A',
    status: 'ACTIVE',
    memberCount: 42,
  },
  {
    classId: 11,
    className: 'Cơ sở dữ liệu - N02',
    subjectName: 'Cơ sở dữ liệu',
    teacherName: 'TS. Phạm Thu Hà',
    joinCode: 'DB2026B2',
    status: 'ACTIVE',
    memberCount: 38,
  },
];

export const mockJoinableClasses: ClassSummaryDto[] = [
  ...mockClasses,
  {
    classId: 12,
    className: 'Hệ điều hành - N03',
    subjectName: 'Hệ điều hành',
    teacherName: 'ThS. Lê Hoàng Nam',
    joinCode: 'OS2026C3',
    status: 'ACTIVE',
    memberCount: 35,
  },
  {
    classId: 13,
    className: 'An toàn thông tin mạng - K21',
    subjectName: 'An toàn thông tin mạng',
    teacherName: 'TS. Vũ Đình Khoa',
    joinCode: 'SEC2025X',
    status: 'ARCHIVED',
    memberCount: 42,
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
  dueAt: '2026-12-30T12:00:00Z',
  lateUntil: '2026-12-31T12:00:00Z',
  allowedExtensions: ['pdf', 'zip', 'java', 'md'],
  files: [
    {
      fileId: 501,
      originalName: 'De_bai_TH03_Socket_HTTP.pdf',
      sizeBytes: 428_512,
      sha256: 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855',
      downloadUrl: '/samples/De_bai_TH03_Socket_HTTP.pdf',
    },
    {
      fileId: 502,
      originalName: 'Huong_dan_NetworkProbeCli.md',
      sizeBytes: 12_480,
      sha256: '9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08',
      downloadUrl: '/samples/Huong_dan_NetworkProbeCli.md',
    },
  ],
};

export const mockAssignments: AssignmentDetailDto[] = [
  mockAssignmentDetail,
  {
    assignmentId: 102,
    classId: 10,
    className: 'Lập trình Mạng máy tính - N01',
    title: 'Bài thực hành 04 — Phân tích gói tin HTTP Keep-Alive & Range',
    description:
      'Sử dụng NetworkProbeCli và curl để kiểm chứng tái sử dụng kết nối TCP, phản hồi 304 Not Modified (ETag) và 206 Partial Content (Range). Nộp file báo cáo PDF hoặc Markdown.',
    status: 'PUBLISHED',
    isLocked: false,
    dueAt: '2026-12-24T12:00:00Z',
    lateUntil: null,
    allowedExtensions: ['pdf', 'md', 'txt'],
    files: [
      {
        fileId: 503,
        originalName: 'Huong_dan_NetworkProbeCli.md',
        sizeBytes: 12_480,
        sha256: '882e512c41c6e6bf529e524ad6c603496baff17680e8fa8d260dc2825d574c80',
        downloadUrl: '/samples/Huong_dan_NetworkProbeCli.md',
      },
    ],
  },
  {
    assignmentId: 201,
    classId: 11,
    className: 'Cơ sở dữ liệu - N02',
    title: 'Bài tập lớn 01 — Thiết kế lược đồ 3NF & Chỉ mục MySQL 8.0',
    description:
      'Chuẩn hóa mô hình dữ liệu về dạng chuẩn 3NF, viết script DDL và giải thích kết quả EXPLAIN cho 3 truy vấn nóng.',
    status: 'PUBLISHED',
    isLocked: false,
    dueAt: '2026-12-25T15:00:00Z',
    lateUntil: '2026-12-26T15:00:00Z',
    allowedExtensions: ['pdf', 'sql', 'zip'],
    files: [],
  },
];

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
        originalName: '2380600636_BaoCao_TH03_v2.pdf',
        sizeBytes: 2_845_120,
        sha256: '2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824',
        downloadUrl: '/samples/report-101.pdf',
      },
      {
        fileId: 9004,
        originalName: '2380600636_src_TH03.zip',
        sizeBytes: 540_211,
        sha256: '486ea46224d1bb4fb680f34f7c9ad96a8f24ec88be73ea8e5a6c65260e9cb8a7',
        downloadUrl: '/samples/source-101.zip',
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
        originalName: '2380600636_BaoCao_TH03_v1.pdf',
        sizeBytes: 2_110_400,
        sha256: 'b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9',
        downloadUrl: '/samples/report-101.pdf',
      },
    ],
    grade: null,
  },
];

export const mockSystemStatus: SystemStatusDto = {
  lanIp: '192.168.1.10',
  httpPort: 8080,
  discoveryUdpPort: 8081,
  dbPortExposedToLan: false,
  usableDiskBytes: 85_899_345_920,
  uptimeSeconds: 4320,
  serverTime: new Date().toISOString(),
};
