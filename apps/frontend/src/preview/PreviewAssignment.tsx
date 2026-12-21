import { previewAttempts } from './PreviewSubmissions';
import { useEffect, useState } from 'react';
import type { AssignmentDetailDto } from '../mocks';
import AssignmentDetail from '../features/assignments/AssignmentDetail';
import { attempts, courses } from './catalog';
import { withSamples } from './sampleFiles';
import MockUpload from './MockUpload';

export default function PreviewAssignment({
  assignment: a,
  student,
  submitted,
}: {
  assignment: AssignmentDetailDto;
  student: boolean;
  submitted: boolean;
}) {
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    const id = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(id);
  }, []);
  const late = now > Date.parse(a.dueAt);
  const closed =
    a.isLocked ||
    a.status !== 'PUBLISHED' ||
    now > Date.parse(a.lateUntil ?? a.dueAt);
  const seconds = Math.max(
    0,
    Math.floor(
      (Date.parse(late && a.lateUntil ? a.lateUntil : a.dueAt) - now) / 1000,
    ),
  );
  const minutes = Math.ceil(seconds / 60);
  const units = [
    ['Ngày', Math.floor(minutes / 1440)],
    ['Giờ', Math.floor(minutes / 60) % 24],
    ['Phút', minutes % 60],
  ] as const;

  const items =
    student && submitted
      ? previewAttempts(
          a.assignmentId,
          withSamples(attempts[a.assignmentId] ?? [], a.assignmentId),
        )
      : [];
  return (
    <AssignmentDetail
      assignment={a}
      student={student}
      course={courses.find((c) => c.classId === a.classId)}
      items={items}
      late={late}
      closed={closed}
      countdown={
        <div
          className="countdown"
          role="timer"
          aria-label={late ? 'Thời gian nộp trễ còn lại' : 'Thời gian còn lại'}
        >
          {units.map(([name, value]) => (
            <div key={name}>
              <strong>{String(value).padStart(2, '0')}</strong>
              <small>{name}</small>
            </div>
          ))}
        </div>
      }
      renderUpload={(onDismiss) => (
        <MockUpload
          extensions={a.allowedExtensions}
          closed={closed}
          onDismiss={onDismiss}
        />
      )}
    />
  );
}
