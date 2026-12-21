import { apiClient } from '../api/client';
import type {
  AssignmentDetailDto,
  AssignmentFileDto,
  ClassSummaryDto,
  SubmissionDto,
  UserDto,
} from '../mocks';

export function valid(condition: unknown): asserts condition {
  if (!condition)
    throw Error('Dữ liệu máy chủ không hợp lệ. Vui lòng kiểm tra lại.');
}

export const text = (s: unknown): s is string =>
  typeof s === 'string' && s.trim().length > 0;
export const validId = (n: number) => Number.isSafeInteger(n) && n > 0;

export async function session(signal: AbortSignal, teacherOnly = false) {
  const { data: user } = await apiClient.get<UserDto>('/auth/me', { signal });
  valid(
    user && validId(user.userId) && text(user.fullName) && text(user.username),
  );
  if (user.role !== 'TEACHER' && (teacherOnly || user.role !== 'STUDENT'))
    throw Error('403 · Bạn không có quyền truy cập trang này.');
  return user;
}

export async function classroom(id: number, signal: AbortSignal) {
  const { data } = await apiClient.get<ClassSummaryDto[]>('/classes', {
    signal,
  });
  valid(Array.isArray(data));
  const course = data.find((c) => c?.classId === id);
  if (!course) throw Error('403 · Không có quyền xem lớp này.');
  valid(
    text(course.className) &&
      text(course.subjectName) &&
      text(course.teacherName) &&
      Number.isInteger(course.memberCount) &&
      course.memberCount >= 0 &&
      ['ACTIVE', 'ARCHIVED'].includes(course.status),
  );
  return course;
}

function files(items: AssignmentFileDto[], kind: 'assignment' | 'submission') {
  valid(Array.isArray(items));
  return items.map((f) => {
    valid(
      f &&
        validId(f.fileId) &&
        text(f.originalName) &&
        text(f.sha256) &&
        Number.isFinite(f.sizeBytes) &&
        f.sizeBytes >= 0,
    );
    const url = '/' + kind + '-files/' + f.fileId + '/download';
    return { ...f, downloadUrl: apiClient.getUri({ url }) };
  });
}

export function checkTask(a: AssignmentDetailDto) {
  valid(
    a &&
      validId(a.assignmentId) &&
      text(a.title) &&
      text(a.dueAt) &&
      Number.isFinite(Date.parse(a.dueAt)) &&
      typeof a.isLocked === 'boolean' &&
      (a.lateUntil == null || Number.isFinite(Date.parse(a.lateUntil))) &&
      ['DRAFT', 'PUBLISHED', 'ARCHIVED'].includes(a.status),
  );
}

export async function assignmentData(
  id: number,
  signal: AbortSignal,
  teacherOnly = false,
) {
  const user = await session(signal, teacherOnly);
  const { data: a } = await apiClient.get<AssignmentDetailDto>(
    '/assignments/' + id,
    { signal },
  );
  checkTask(a);
  valid(
    a.assignmentId === id &&
      validId(a.classId) &&
      text(a.className) &&
      typeof a.description === 'string' &&
      Array.isArray(a.allowedExtensions) &&
      a.allowedExtensions.every(text),
  );
  if (user.role === 'STUDENT' && a.status === 'DRAFT')
    throw Error('403 · Bài tập chưa được công bố.');
  const course = await classroom(a.classId, signal);
  return {
    user,
    course,
    assignment: { ...a, files: files(a.files, 'assignment') },
  };
}

export function attempts(
  items: SubmissionDto[],
  student = false,
): SubmissionDto[] {
  valid(Array.isArray(items));
  const ids = new Set<number>();
  return items
    .map((s) => {
      valid(
        s &&
          validId(s.submissionId) &&
          !ids.has(s.submissionId) &&
          validId(s.attemptNo) &&
          text(s.submittedAt) &&
          Number.isFinite(Date.parse(s.submittedAt)) &&
          typeof s.isLate === 'boolean',
      );
      ids.add(s.submissionId);
      const grade = student && s.grade?.status !== 'PUBLISHED' ? null : s.grade;
      if (grade != null)
        valid(
          Number.isFinite(grade.score) &&
            ['DRAFT', 'PUBLISHED'].includes(grade.status) &&
            (grade.feedback == null || typeof grade.feedback === 'string'),
        );
      return { ...s, grade, files: files(s.files, 'submission') };
    })
    .sort((a, b) => b.attemptNo - a.attemptNo);
}
