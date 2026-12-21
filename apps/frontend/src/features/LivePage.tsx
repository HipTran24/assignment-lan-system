import { useEffect, useState, type ReactNode } from 'react';
import { LoadingSkeleton } from '../components/ui-kit';
import { errorText } from './errorText';

type Props<T> = {
  id: number;
  load: (id: number, signal: AbortSignal) => Promise<T>;
  children: (data: T) => ReactNode;
};

export function LivePage<T>(props: Props<T>) {
  return <Request key={props.id} {...props} />;
}

function Request<T>({ id, load, children }: Props<T>) {
  const [data, setData] = useState<T>();
  const [error, setError] = useState('');
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    if (!Number.isSafeInteger(id) || id <= 0) {
      setError('404 · Đường dẫn không hợp lệ.');
      return;
    }
    const controller = new AbortController();
    const { signal } = controller;
    load(id, signal).then(
      (result) => {
        if (!signal.aborted) setData(result);
      },
      (reason) => {
        if (!signal.aborted) setError(errorText(reason));
      },
    );
    return () => controller.abort();
  }, [id, load, retry]);

  if (error)
    return (
      <div className="panel" role="alert">
        {error}{' '}
        <button
          className="primary"
          onClick={() => {
            setError('');
            setRetry((n) => n + 1);
          }}
        >
          Thử lại
        </button>
      </div>
    );
  return data === undefined ? <LoadingSkeleton /> : children(data);
}

export function useConnection() {
  const [online, setOnline] = useState(navigator.onLine);
  useEffect(() => {
    const update = () => setOnline(navigator.onLine);
    window.addEventListener('online', update);
    window.addEventListener('offline', update);
    return () => {
      window.removeEventListener('online', update);
      window.removeEventListener('offline', update);
    };
  }, []);
  return online ? 'normal' : 'offline';
}
