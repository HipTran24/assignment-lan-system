import { useState, useEffect } from 'react';
import { CloudUpload, X, Info, Upload, FileText } from 'lucide-react';

export default function MockUpload({
  extensions,
  onDismiss,
  closed,
}: {
  extensions: string[];
  onDismiss?: () => void;
  closed: boolean;
}) {
  const [files, setFiles] = useState<File[]>([]);
  const [error, setError] = useState('');
  const [progress, setProgress] = useState(0);
  const busy = progress > 0 && progress < 100;
  useEffect(() => {
    if (!busy) return;
    const timer = setInterval(
      () => setProgress((p) => Math.min(100, p + 10)),
      150,
    );
    return () => clearInterval(timer);
  }, [busy]);
  function change(next: File[]) {
    if (closed || busy) return;
    if (next.length > 5) return setError('Chỉ chọn tối đa 5 tệp.');
    if (next.reduce((n, f) => n + f.size, 0) > 50 * 1024 ** 2)
      return setError('Tổng dung lượng vượt 50 MiB.');
    if (
      next.some(
        (f) =>
          !extensions.some((ext) => f.name.toLowerCase().endsWith('.' + ext)),
      )
    )
      return setError('Định dạng tệp không được hỗ trợ.');
    setError('');
    setFiles(next);
    setProgress(0);
  }
  return (
    <div id="submit">
      {closed ? (
        <p>Đã đóng nhận bài.</p>
      ) : (
        <>
          <label
            className="drop"
            onDragOver={(e) => e.preventDefault()}
            onDrop={(e) => {
              e.preventDefault();
              change([...files, ...Array.from(e.dataTransfer.files)]);
            }}
          >
            <input
              className="sr-only"
              type="file"
              multiple
              disabled={busy}
              accept={extensions.map((e) => '.' + e).join(',')}
              onChange={(e) => {
                change([...files, ...Array.from(e.target.files ?? [])]);
                e.target.value = '';
              }}
            />
            <CloudUpload size={30} />
            <strong>Kéo thả tệp vào đây</strong>
            <span>
              hoặc <u>chọn từ máy</u>
            </span>
          </label>
          <small>
            {extensions.join(', ').toUpperCase()} · 1–5 tệp · Tối đa 50 MiB
          </small>
          {files.map((f, i) => (
            <div className="file" key={i}>
              <FileText size={16} />
              <span className="break-all">{f.name}</span>
              <small>
                {f.size >= 1048576
                  ? (f.size / 1048576).toFixed(2) + ' MiB'
                  : Math.ceil(f.size / 1024) + ' KiB'}
              </small>
              <button
                disabled={busy}
                aria-label={'Bỏ ' + f.name}
                onClick={() => change(files.filter((_, j) => i !== j))}
              >
                <X size={18} />
              </button>
            </div>
          ))}
          {error && (
            <p role="alert" className="text-red-800">
              {error}{' '}
              <button className="underline p-1" onClick={() => setError('')}>
                Đóng
              </button>
            </p>
          )}
          {busy && (
            <progress
              className="w-full"
              value={progress}
              max="100"
              aria-label="Tiến độ mô phỏng"
            />
          )}
          {onDismiss && (
            <div className="notice">
              <Info size={17} />
              Bài nộp mới sẽ tạo phiên bản tiếp theo trong lịch sử nộp.
            </div>
          )}
          <div className="actions">
            <span role="status">
              {progress === 100
                ? 'Đã thử xong. Không có tệp nào được gửi.'
                : 'Mô phỏng · Không lưu tệp'}
            </span>
            {onDismiss && (
              <button className="cancel" onClick={onDismiss}>
                Hủy
              </button>
            )}
            <button
              className="primary"
              disabled={!files.length || busy || !!error}
              onClick={() => setProgress(10)}
            >
              <Upload size={16} />
              {busy ? progress + '%' : onDismiss ? 'Nộp lại' : 'Nộp bài'}
            </button>
          </div>
        </>
      )}
    </div>
  );
}
