import { apiClient, isMockMode } from './client';
import { mockApi } from '../mocks/mockApi';
import type {
  AssignmentDetailDto,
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

  async join(user: UserDto, joinCode: string): Promise<ClassSummaryDto> {
    if (isMockMode()) {
      return mockApi.joinClass(user, joinCode);
    }
    const { data } = await apiClient.post<ClassSummaryDto>('/classes/join', {
      joinCode: joinCode.trim().toUpperCase(),
    });
    return data;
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
};

export const submissionApi = {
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
