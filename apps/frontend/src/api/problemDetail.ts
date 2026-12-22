import axios from 'axios';

/**
 * Cau truc loi chuan RFC 7807 ProblemDetail khop docs/API_CONTRACT.md.
 */
export interface ApiProblemDetail {
  type?: string;
  title: string;
  status: number;
  detail: string;
  code: string;
  timestamp: string;
  instance?: string;
  lockedUntil?: string;
}

const DEFAULT_TITLES: Record<number, string> = {
  0: 'Mất kết nối máy chủ LAN',
  400: 'Dữ liệu gửi lên không hợp lệ',
  401: 'Phiên đăng nhập đã hết hạn',
  403: 'Không có quyền truy cập',
  404: 'Không tìm thấy dữ liệu',
  409: 'Xung đột dữ liệu',
  413: 'Tệp vượt quá dung lượng cho phép',
  415: 'Định dạng tệp không được hỗ trợ',
  423: 'Tài khoản hoặc bài tập đang bị khóa',
  429: 'Quá nhiều yêu cầu',
  500: 'Lỗi hệ thống máy chủ',
  503: 'Máy chủ tạm thời không sẵn sàng',
  507: 'Ổ đĩa máy chủ không đủ dung lượng trống',
};

const DEFAULT_DETAILS: Record<number, string> = {
  0: 'Không thể kết nối tới máy chủ trong mạng LAN. Vui lòng kiểm tra dây mạng / Wi-Fi và thử lại.',
  401: 'Vui lòng đăng nhập lại để tiếp tục.',
  403: 'Bạn không có quyền thực hiện thao tác này.',
  404: 'Tài nguyên bạn yêu cầu không tồn tại hoặc đã bị gỡ bỏ.',
  413: 'Tổng dung lượng tệp vượt quá giới hạn 50 MiB.',
  415: 'Nội dung hoặc phần mở rộng tệp không nằm trong danh sách cho phép.',
  423: 'Tài khoản đang tạm khóa hoặc bài tập đã đóng nhận bài.',
  429: 'Bạn đã gửi quá nhiều yêu cầu liên tiếp. Vui lòng đợi ít phút rồi thử lại.',
  507: 'Ổ đĩa lưu trữ của máy chủ không còn đủ dung lượng trống an toàn.',
};

export function createProblemDetail(
  status: number,
  code: string,
  detail: string,
  extras?: Partial<ApiProblemDetail>,
): ApiProblemDetail {
  return {
    type: 'about:blank',
    title: extras?.title || DEFAULT_TITLES[status] || 'Yêu cầu thất bại',
    status,
    detail,
    code,
    timestamp: extras?.timestamp || new Date().toISOString(),
    instance: extras?.instance,
    lockedUntil: extras?.lockedUntil,
  };
}

export function isApiProblemDetail(value: unknown): value is ApiProblemDetail {
  if (!value || typeof value !== 'object') return false;
  const candidate = value as Record<string, unknown>;
  return (
    typeof candidate.status === 'number' &&
    typeof candidate.detail === 'string' &&
    typeof candidate.code === 'string'
  );
}

/**
 * Chuan hoa moi loi (AxiosError, ProblemDetail, Error thuong) thanh ApiProblemDetail
 * de ErrorPanel hien thi dong nhat tren toan he thong.
 */
export function parseProblemDetail(error: unknown): ApiProblemDetail {
  if (isApiProblemDetail(error)) {
    return {
      ...error,
      title: error.title || DEFAULT_TITLES[error.status] || 'Yêu cầu thất bại',
      timestamp: error.timestamp || new Date().toISOString(),
    };
  }

  if (axios.isAxiosError(error)) {
    const res = error.response;
    if (!res) {
      const isTimeout = error.code === 'ECONNABORTED';
      return createProblemDetail(
        0,
        isTimeout ? 'REQUEST_TIMEOUT' : 'LAN_OFFLINE',
        isTimeout
          ? 'Quá thời gian phản hồi từ máy chủ LAN. Vui lòng thử lại.'
          : DEFAULT_DETAILS[0],
      );
    }

    const status = res.status;
    const data = (res.data ?? {}) as Record<string, unknown>;
    const code =
      typeof data.code === 'string' && data.code.trim()
        ? data.code.trim()
        : `HTTP_${status}`;
    const detail =
      typeof data.detail === 'string' && data.detail.trim()
        ? data.detail.trim()
        : typeof data.message === 'string' && data.message.trim()
          ? data.message.trim()
          : DEFAULT_DETAILS[status] || 'Yêu cầu chưa thành công. Vui lòng thử lại.';
    const title =
      typeof data.title === 'string' && data.title.trim()
        ? data.title.trim()
        : DEFAULT_TITLES[status] || `Lỗi HTTP ${status}`;
    const timestamp =
      typeof data.timestamp === 'string' && data.timestamp.trim()
        ? data.timestamp
        : new Date().toISOString();
    const instance =
      typeof data.instance === 'string' ? data.instance : error.config?.url;
    const lockedUntil =
      typeof data.lockedUntil === 'string' ? data.lockedUntil : undefined;

    return {
      type: typeof data.type === 'string' ? data.type : 'about:blank',
      title,
      status,
      detail,
      code,
      timestamp,
      instance,
      lockedUntil,
    };
  }

  if (error instanceof Error) {
    return createProblemDetail(500, 'CLIENT_ERROR', error.message || 'Đã xảy ra lỗi không xác định.');
  }

  return createProblemDetail(500, 'UNKNOWN_ERROR', 'Đã xảy ra lỗi không xác định. Vui lòng thử lại.');
}
