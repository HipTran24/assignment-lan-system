import {
  mockClasses,
  mockSubmissions,
  mockAssignmentDetail as seed,
  type AssignmentDetailDto,
  type SubmissionDto,
} from '../mocks';

export const courses = [
  mockClasses[0],
  ...[
    {
      classId: 11,
      subjectName: 'Cơ sở dữ liệu',
      teacherName: 'ThS. Trần Văn An',
      memberCount: 35,
      code: 'N02',
    },
    {
      classId: 12,
      subjectName: 'Công nghệ phần mềm',
      teacherName: 'ThS. Lê Văn Nam',
      memberCount: 38,
      code: 'N03',
    },
  ].map((c) => ({ ...c, className: c.subjectName + ' - ' + c.code })),
];

function example(
  id: number,
  course: number,
  title: string,
  description: string,
  days: number,
): AssignmentDetailDto {
  const c = courses[course];
  return {
    ...seed,
    assignmentId: id,
    classId: c.classId,
    className: c.className,
    title,
    description,
    files: [],
    lateUntil: null,
    dueAt: new Date(Date.parse(seed.dueAt) + days * 86400000).toISOString(),
  };
}
export const assignments = [
  seed,
  example(
    102,
    0,
    'Bài thực hành 02 — Kết nối TCP',
    'Viết ứng dụng TCP Echo và mô tả quá trình kết nối giữa máy khách và máy chủ.',
    -2,
  ),
  example(
    103,
    1,
    'Thiết kế cơ sở dữ liệu — Mô hình quan hệ',
    'Thiết kế sơ đồ thực thể và xác định khóa chính, khóa ngoại cho hệ thống thư viện.',
    -4,
  ),
  example(
    104,
    1,
    'Truy vấn SQL — Thống kê dữ liệu',
    'Viết các truy vấn tổng hợp, nhóm và sắp xếp dữ liệu mượn sách theo tháng.',
    2,
  ),
  example(
    105,
    2,
    'Đặc tả yêu cầu — Phân tích ca sử dụng',
    'Mô tả tác nhân và luồng xử lý chính của chức năng nộp bài.',
    -3,
  ),
  example(
    106,
    2,
    'Kiểm thử phần mềm — Thiết kế ca kiểm thử',
    'Lập bảng ca kiểm thử cho chức năng đăng nhập và trình bày kết quả mong đợi.',
    4,
  ),
];
export const attempts: Record<number, SubmissionDto[]> = {
  [seed.assignmentId]: mockSubmissions,
};
for (const a of assignments.filter((a) =>
  [102, 105].includes(a.assignmentId),
)) {
  const sample = mockSubmissions[1];
  attempts[a.assignmentId] = [
    {
      ...sample,
      submissionId: a.assignmentId,
      dueAtSnapshot: a.dueAt,
      submittedAt: new Date(Date.parse(a.dueAt) - 3600000).toISOString(),
      grade: null,
      files: [
        {
          ...sample.files[0],
          originalName: 'Bao_cao_' + a.assignmentId + '.pdf',
          downloadUrl: '',
        },
      ],
    },
  ];
}
export const overdue = (a: AssignmentDetailDto) =>
  Date.now() > Date.parse(a.lateUntil ?? a.dueAt);
