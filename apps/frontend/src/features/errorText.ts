export function errorText(e: unknown) {
  const err = e as {
    response?: { status: number; data?: { detail?: string; code?: string } };
    message?: string;
    isAxiosError?: boolean;
  };
  const r = err?.response;
  if (!r) {
    if (err?.isAxiosError) return 'Mất kết nối máy chủ. Vui lòng thử lại.';
    return e instanceof Error && !(e instanceof TypeError)
      ? e.message
      : 'Không đọc được dữ liệu máy chủ.';
  }
  const messages: Record<number, string> = {
    401: 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.',
    403: 'Bạn không có quyền thực hiện thao tác này.',
    404: 'Không tìm thấy dữ liệu yêu cầu.',
  };
  const detail = typeof r.data?.detail === 'string' ? r.data.detail : '';
  return [
    r.status,
    r.data?.code,
    messages[r.status] ||
      detail ||
      'Yêu cầu chưa thành công. Vui lòng thử lại.',
  ]
    .filter(Boolean)
    .join(' · ');
}
