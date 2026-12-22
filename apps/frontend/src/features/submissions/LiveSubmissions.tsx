import { useParams } from 'react-router-dom';
import { apiClient } from '../../api/client';
import AppShell from '../../layouts/AppShell';
import Submissions from './Submissions';
import { download, type StudentRow, type GradingService } from './model';
import { LivePage, useConnection } from '../LivePage';
import { assignmentData, attempts, text, valid, validId } from '../liveData';

async function load(id: number, signal: AbortSignal) {
  const data = await assignmentData(id, signal, true);
  const result = await apiClient.get('/assignments/' + id + '/submissions', {
    signal,
  });
  valid(Array.isArray(result.data));
  const ids = new Set<number>();
  const rows: StudentRow[] = result.data.map((item) => {
    const student = item?.student ?? item;
    const studentId = student?.studentId ?? student?.userId;
    valid(
      validId(studentId) &&
        !ids.has(studentId) &&
        text(student.fullName) &&
        text(student.studentCode),
    );
    ids.add(studentId);
    return {
      studentId,
      studentCode: student.studentCode,
      fullName: student.fullName,
      submissions: attempts(item.history ?? item.submissions ?? item.attempts),
    };
  });
  return { ...data, rows };
}

export default function LiveSubmissions() {
  const assignmentId = Number(useParams().assignmentId);
  const connection = useConnection();
  const service: GradingService = {
    preview: false,
    async save(id, input) {
      await apiClient.put('/submissions/' + id + '/grade', input);
    },
    async publish(id) {
      await apiClient.post('/submissions/' + id + '/grade/publish');
    },
    async exportAll(type) {
      const res = await apiClient.get<Blob>(
        '/assignments/' + assignmentId + '/export',
        { params: { type }, responseType: 'blob' },
      );
      if (!res.data.size || /html|json/.test(res.data.type))
        throw Error('Không tải được tệp xuất.');
      download(
        res.data,
        'bai-tap-' + assignmentId + (type === 'grades' ? '.csv' : '.zip'),
      );
    },
  };
  return (
    <LivePage id={assignmentId} load={load}>
      {(data) => (
        <AppShell
          user={data.user}
          courses={[data.course]}
          current={data.assignment}
          connection={connection}
        >
          <Submissions
            assignment={data.assignment}
            initialRows={data.rows}
            service={service}
            back={'/classes/' + data.course.classId}
          />
        </AppShell>
      )}
    </LivePage>
  );
}
