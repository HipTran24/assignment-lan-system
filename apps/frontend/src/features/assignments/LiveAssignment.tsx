import { useEffect, useState } from 'react';
import { useParams } from 'react-router-dom';
import { apiClient } from '../../api/client';
import AppShell from '../../layouts/AppShell';
import { LivePage, useConnection } from '../LivePage';
import { assignmentData, attempts } from '../liveData';
import AssignmentDetail from './AssignmentDetail';

async function load(id: number, signal: AbortSignal) {
  const data = await assignmentData(id, signal);
  const items =
    data.user.role === 'STUDENT'
      ? attempts(
          (
            await apiClient.get('/assignments/' + id + '/submissions', {
              signal,
            })
          ).data,
          true,
        )
      : [];
  return { ...data, items };
}

function Detail({
  user,
  course,
  assignment,
  items,
}: Awaited<ReturnType<typeof load>>) {
  const connection = useConnection();
  const [now, setNow] = useState(Date.now);
  const due = Date.parse(assignment.dueAt);
  const end = assignment.lateUntil ? Date.parse(assignment.lateUntil) : due;
  useEffect(() => {
    const next = now < due ? due : end;
    if (next <= now) return;
    const timer = setTimeout(
      () => setNow(Date.now()),
      Math.min(next - now + 1, 86400000),
    );
    return () => clearTimeout(timer);
  }, [due, end, now]);
  return (
    <AppShell
      user={user}
      courses={[course]}
      current={assignment}
      connection={connection}
    >
      <AssignmentDetail
        assignment={assignment}
        student={user.role === 'STUDENT'}
        course={course}
        items={items}
        backToClass={'/classes/' + course.classId}
        closed={
          assignment.isLocked ||
          assignment.status !== 'PUBLISHED' ||
          course.status === 'ARCHIVED' ||
          now >= end
        }
        late={now >= due}
        countdown={null}
      />
    </AppShell>
  );
}

export default function LiveAssignment() {
  const { assignmentId } = useParams();
  return (
    <LivePage id={Number(assignmentId)} load={load}>
      {(data) => <Detail {...data} />}
    </LivePage>
  );
}
