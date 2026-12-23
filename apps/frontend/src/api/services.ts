import { apiClient, isMockMode } from './client';
import { mockApi } from '../mocks/mockApi';
import type {
  AssignmentDetailDto,
  AssignmentFileDto,
  AuditLogPageDto,
  ClassMemberDto,
  ClassSummaryDto,
  Role,
  SubjectDto,
  SubmissionDto,
  SystemStatusDto,
  UserDto,
} from '../mocks';

export interface CreateClassPayload {
  className: string;
  subjectId?: number;
  newSubjectName?: string;
  description?: string;
}

export interface UpsertAssignmentPayload {
  title: string;
  description: string;
  dueAt: string;
  lateUntil: string | null;
  allowedExtensions: string[];
}

export interface AuditLogQuery {
  page?: number;
  size?: number;
  action?: string;
  from?: string;
  to?: string;
}

export const authApi = {
  async login(username: string, password: string): Promise<UserDto> {
    if (isMockMode()) {
      return mockApi.login(username, password);
    }
    const { data } = await apiClient.post<UserDto>('/auth/login', {
      username,
      password,
    });
    return data;
  },

  async loginAsMockRole(role: Role): Promise<UserDto> {
    return mockApi.loginAsRole(role);
  },

  async logout(): Promise<void> {
    if (isMockMode()) {
      return mockApi.logout();
    }
    await apiClient.post('/auth/logout');
  },

  async me(): Promise<UserDto> {
    if (isMockMode()) {
      return mockApi.me();
    }
    const { data } = await apiClient.get<UserDto>('/auth/me');
    return data;
  },
};

export const subjectApi = {
  async list(): Promise<SubjectDto[]> {
    if (isMockMode()) {
      return mockApi.listSubjects();
    }
    const { data } = await apiClient.get<SubjectDto[]>('/subjects');
    return data;
  },
};

export const classApi = {
  async list(user: UserDto): Promise<ClassSummaryDto[]> {
    if (isMockMode()) {
      return mockApi.listClasses(user);
    }
    const { data } = await apiClient.get<ClassSummaryDto[]>('/classes');
    return data;
  },

  async create(user: UserDto, payload: CreateClassPayload): Promise<ClassSummaryDto> {
    if (isMockMode()) {
      return mockApi.createClass(user, payload);
    }
    const { data } = await apiClient.post<ClassSummaryDto>('/classes', payload);
    return data;
  },

  async archive(user: UserDto, classId: number): Promise<ClassSummaryDto> {
    if (isMockMode()) {
      return mockApi.archiveClass(user, classId);
    }
    const { data } = await apiClient.patch<ClassSummaryDto>(
      `/classes/${classId}/archive`,
    );
    return data;
  },

  async join(user: UserDto, joinCode: string): Promise<ClassSummaryDto> {
    if (isMockMode()) {
      return mockApi.joinClass(user, joinCode);
    }
    const { data } = await apiClient.post<ClassSummaryDto>('/classes/join', {
      joinCode: joinCode.trim().toUpperCase(),
    });
    return data;
  },

  async listMembers(classId: number): Promise<ClassMemberDto[]> {
    if (isMockMode()) {
      return mockApi.listClassMembers(classId);
    }
    const { data } = await apiClient.get<ClassMemberDto[]>(
      `/classes/${classId}/members`,
    );
    return data;
  },

  async removeMember(
    user: UserDto,
    classId: number,
    studentId: number,
  ): Promise<void> {
    if (isMockMode()) {
      return mockApi.removeClassMember(user, classId, studentId);
    }
    await apiClient.delete(`/classes/${classId}/members/${studentId}`);
  },
};

export const assignmentApi = {
  async listByClass(classId: number): Promise<AssignmentDetailDto[]> {
    if (isMockMode()) {
      return mockApi.listAssignmentsByClass(classId);
    }
    const { data } = await apiClient.get<AssignmentDetailDto[]>(
      `/classes/${classId}/assignments`,
    );
    return data;
  },

  async getDetail(assignmentId: number): Promise<AssignmentDetailDto> {
    if (isMockMode()) {
      return mockApi.getAssignmentDetail(assignmentId);
    }
    const { data } = await apiClient.get<AssignmentDetailDto>(
      `/assignments/${assignmentId}`,
    );
    return data;
  },

  async create(
    user: UserDto,
    classId: number,
    payload: UpsertAssignmentPayload,
  ): Promise<AssignmentDetailDto> {
    if (isMockMode()) {
      return mockApi.createAssignment(user, classId, payload);
    }
    const { data } = await apiClient.post<AssignmentDetailDto>(
      `/classes/${classId}/assignments`,
      payload,
    );
    return data;
  },

  async update(
    user: UserDto,
    assignmentId: number,
    payload: UpsertAssignmentPayload,
  ): Promise<AssignmentDetailDto> {
    if (isMockMode()) {
      return mockApi.updateAssignment(user, assignmentId, payload);
    }
    const { data } = await apiClient.put<AssignmentDetailDto>(
      `/assignments/${assignmentId}`,
      payload,
    );
    return data;
  },

  async publish(user: UserDto, assignmentId: number): Promise<AssignmentDetailDto> {
    if (isMockMode()) {
      return mockApi.publishAssignment(user, assignmentId);
    }
    const { data } = await apiClient.post<AssignmentDetailDto>(
      `/assignments/${assignmentId}/publish`,
    );
    return data;
  },

  async lock(
    user: UserDto,
    assignmentId: number,
    locked: boolean,
  ): Promise<AssignmentDetailDto> {
    if (isMockMode()) {
      return mockApi.lockAssignment(user, assignmentId, locked);
    }
    const { data } = await apiClient.patch<AssignmentDetailDto>(
      `/assignments/${assignmentId}/lock`,
      { locked },
    );
    return data;
  },

  async archive(user: UserDto, assignmentId: number): Promise<AssignmentDetailDto> {
    if (isMockMode()) {
      return mockApi.archiveAssignment(user, assignmentId);
    }
    const { data } = await apiClient.patch<AssignmentDetailDto>(
      `/assignments/${assignmentId}/archive`,
    );
    return data;
  },

  async uploadFiles(
    assignmentId: number,
    files: File[],
    onProgress?: (percent: number) => void,
  ): Promise<AssignmentFileDto[]> {
    if (isMockMode()) {
      return mockApi.uploadAssignmentFiles(assignmentId, files, onProgress);
    }
    const formData = new FormData();
    for (const file of files) {
      formData.append('files', file);
    }
    const { data } = await apiClient.post<AssignmentFileDto[]>(
      `/assignments/${assignmentId}/files`,
      formData,
      {
        headers: { 'Content-Type': 'multipart/form-data' },
        onUploadProgress: (evt) => {
          if (evt.total && evt.total > 0) {
            onProgress?.(Math.min(100, Math.round((evt.loaded * 100) / evt.total)));
          }
        },
      },
    );
    return data;
  },

  async deleteFile(assignmentId: number, fileId: number): Promise<void> {
    if (isMockMode()) {
      return mockApi.deleteAssignmentFile(assignmentId, fileId);
    }
    await apiClient.delete(`/assignments/${assignmentId}/files/${fileId}`);
  },
};

export const submissionApi = {
  async listMine(): Promise<SubmissionDto[]> {
    if (isMockMode()) {
      return mockApi.listMySubmissions();
    }
    const { data } = await apiClient.get<SubmissionDto[]>('/my-submissions');
    return data;
  },

  async listByAssignment(assignmentId: number): Promise<SubmissionDto[]> {
    if (isMockMode()) {
      return mockApi.listSubmissions(assignmentId);
    }
    const { data } = await apiClient.get<SubmissionDto[]>(
      `/assignments/${assignmentId}/submissions`,
    );
    return data;
  },

  async submit(
    assignmentId: number,
    files: File[],
    clientRequestId: string,
    onProgress?: (percent: number) => void,
  ): Promise<SubmissionDto> {
    if (isMockMode()) {
      return mockApi.submitAssignment(assignmentId, files, clientRequestId, onProgress);
    }

    const formData = new FormData();
    formData.append('clientRequestId', clientRequestId);
    for (const file of files) {
      formData.append('files', file);
    }

    const { data } = await apiClient.post<SubmissionDto>(
      `/assignments/${assignmentId}/submissions`,
      formData,
      {
        headers: { 'Content-Type': 'multipart/form-data' },
        onUploadProgress: (evt) => {
          if (evt.total && evt.total > 0) {
            const pct = Math.min(100, Math.round((evt.loaded * 100) / evt.total));
            onProgress?.(pct);
          }
        },
      },
    );
    return data;
  },
};

export const systemApi = {
  async getSystemStatus(user: UserDto): Promise<SystemStatusDto> {
    if (isMockMode()) {
      return mockApi.getSystemStatus(user);
    }
    const { data } = await apiClient.get<SystemStatusDto>('/admin/system');
    return data;
  },
};

export interface AdminUserSummaryDto {
  userId: number;
  username: string;
  fullName: string;
  role: Role;
  studentCode: string | null;
  email: string | null;
  active: boolean;
  locked: boolean;
}

export interface CreateAdminUserPayload {
  role: 'TEACHER' | 'STUDENT';
  fullName: string;
  username?: string;
  studentCode?: string;
  email?: string;
  password?: string;
  classId?: number | null;
}

export interface CreateAdminUserResult {
  user: AdminUserSummaryDto;
  initialPassword: string;
  enrolledToClass: boolean;
}

export interface BulkImportStudentsResult {
  totalParsed: number;
  createdCount: number;
  existingCount: number;
  enrolledToClassCount: number;
  invalidLines: string[];
  createdStudents: AdminUserSummaryDto[];
}

export interface ResetAdminPasswordResult {
  user: AdminUserSummaryDto;
  newPassword: string;
}

export const adminUserApi = {
  async list(): Promise<AdminUserSummaryDto[]> {
    if (isMockMode()) {
      return mockApi.listAdminUsers();
    }
    const { data } = await apiClient.get<AdminUserSummaryDto[]>('/admin/users');
    return data;
  },

  async create(payload: CreateAdminUserPayload): Promise<CreateAdminUserResult> {
    if (isMockMode()) {
      return mockApi.createAdminUser(payload);
    }
    const { data } = await apiClient.post<CreateAdminUserResult>(
      '/admin/users',
      payload,
    );
    return data;
  },

  async importStudents(
    rawText: string,
    classId?: number | null,
  ): Promise<BulkImportStudentsResult> {
    if (isMockMode()) {
      return mockApi.importAdminStudents(rawText, classId ?? null);
    }
    const { data } = await apiClient.post<BulkImportStudentsResult>(
      '/admin/users/import-students',
      {
        rawText,
        classId: classId ?? null,
      },
    );
    return data;
  },

  async importStudentsFile(
    file: File,
    classId?: number | null,
  ): Promise<BulkImportStudentsResult> {
    if (isMockMode()) {
      const { parseXlsxFileToTsv } = await import('../utils/xlsxRoster');
      const isXlsx = file.name.toLowerCase().endsWith('.xlsx');
      const text = isXlsx ? await parseXlsxFileToTsv(file) : await file.text();
      return mockApi.importAdminStudents(text, classId ?? null);
    }
    const formData = new FormData();
    formData.append('file', file);
    if (classId != null) {
      formData.append('classId', String(classId));
    }
    const { data } = await apiClient.post<BulkImportStudentsResult>(
      '/admin/users/import-students-file',
      formData,
      { headers: { 'Content-Type': 'multipart/form-data' } },
    );
    return data;
  },

  async updateStatus(
    userId: number,
    active: boolean,
  ): Promise<AdminUserSummaryDto> {
    if (isMockMode()) {
      return mockApi.updateAdminUserStatus(userId, active);
    }
    const { data } = await apiClient.patch<AdminUserSummaryDto>(
      `/admin/users/${userId}/status`,
      { active },
    );
    return data;
  },

  async resetPassword(
    userId: number,
    newPassword?: string,
  ): Promise<ResetAdminPasswordResult> {
    if (isMockMode()) {
      return mockApi.resetAdminUserPassword(userId, newPassword);
    }
    const { data } = await apiClient.post<ResetAdminPasswordResult>(
      `/admin/users/${userId}/reset-password`,
      { newPassword: newPassword ?? '' },
    );
    return data;
  },
};

export const auditApi = {
  async listLogs(user: UserDto, query: AuditLogQuery = {}): Promise<AuditLogPageDto> {
    if (isMockMode()) {
      return mockApi.listAuditLogs(user, query);
    }
    const params: Record<string, string | number> = {
      page: query.page ?? 0,
      size: query.size ?? 20,
    };
    if (query.action) params.action = query.action;
    if (query.from) params.from = query.from;
    if (query.to) params.to = query.to;
    const { data } = await apiClient.get<AuditLogPageDto>('/admin/logs', { params });
    return data;
  },
};
