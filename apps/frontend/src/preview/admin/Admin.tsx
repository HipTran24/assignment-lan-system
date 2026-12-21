import { useEffect, useState } from 'react';
import { useParams } from 'react-router-dom';
import { LoadingSkeleton, EmptyState } from '../../components/ui-kit';
import { UsersPage, accounts } from './Users';
import { Subjects, subjects } from './Subjects';
import { Logs, System } from './Monitor';
import './admin.css';

export default function Admin({
  state,
  reset,
}: {
  state: string;
  reset: () => void;
}) {
  const { page } = useParams();
  const [users, setUsers] = useState(accounts);
  const [courses, setCourses] = useState(subjects);
  useEffect(() => {
    window.scrollTo(0, 0);
  }, [page]);
  if (state === 'loading') return <LoadingSkeleton />;
  if (state === 'empty')
    return <EmptyState>Chưa có dữ liệu quản trị.</EmptyState>;
  if (state === 'error' || state === 'offline')
    return (
      <div className="panel" role="alert">
        {state === 'error'
          ? 'HTTP 503 · Không tải được dữ liệu.'
          : 'LAN_OFFLINE · Mất kết nối máy chủ.'}
        <button className="primary" onClick={reset}>
          Thử lại
        </button>
      </div>
    );
  return (
    <article className="admin-demo">
      {page === 'users' ? (
        <UsersPage rows={users} update={setUsers} />
      ) : page === 'subjects' ? (
        <Subjects rows={courses} update={setCourses} />
      ) : page === 'logs' ? (
        <Logs />
      ) : page === 'system' ? (
        <System />
      ) : (
        <EmptyState>404 · Không tìm thấy trang quản trị.</EmptyState>
      )}
    </article>
  );
}
