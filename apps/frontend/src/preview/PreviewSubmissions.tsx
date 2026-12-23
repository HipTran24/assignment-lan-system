import { useMemo } from 'react';
import type { AssignmentDetailDto, SubmissionDto } from '../mocks';
import Submissions from '../features/submissions/Submissions';
import {
  download,
  type StudentRow,
  type GradingService,
} from '../features/submissions/model';
import { roster } from './PreviewClass';
import { attempts } from './catalog';
import { withSamples } from './sampleFiles';

const key = (id: number) => 'lanclass:demo-grades:' + id;
type Overrides = Record<number, SubmissionDto['grade']>;
function grades(id: number): Overrides {
  return JSON.parse(sessionStorage.getItem(key(id)) || '{}');
}
export function previewAttempts(id: number, items: SubmissionDto[]) {
  const saved = grades(id);
  return items.map((s) => ({ ...s, grade: saved[s.submissionId] ?? s.grade }));
}
function buildRows(a: AssignmentDetailDto): StudentRow[] {
  const seed = attempts[a.assignmentId] ?? [];
  const example = seed[0];
  const due = Date.parse(a.dueAt);
  return roster(42).map(({ id, name, code }, i) => {
    const submissions: SubmissionDto[] =
      i === 0
        ? seed
        : i % 5 === 3 || !example
          ? []
          : [
              {
                ...example,
                submissionId: a.assignmentId * 10000 + i,
                attemptNo: 1,
                submittedAt: new Date(
                  due + (i % 6 === 2 ? 1 : -1) * (i + 1) * 120000,
                ).toISOString(),
                isLate: i % 6 === 2,
                files: example.files.map((f) => ({
                  ...f,
                  originalName: f.originalName
                    .replace('2380600636', code)
                    .replace('_v2', '_v1'),
                })),
                grade:
                  i < 26 && i !== 2
                    ? {
                        score: i === 1 ? 8.5 : 7 + (i % 12) / 4,
                        feedback: 'Bài làm đáp ứng yêu cầu.',
                        status: i % 3 === 1 ? 'DRAFT' : 'PUBLISHED',
                        publishedAt: i % 3 === 1 ? null : a.dueAt,
                      }
                    : null,
              },
            ];
    return {
      studentId: id,
      studentCode: code,
      fullName: name,
      submissions: previewAttempts(
        a.assignmentId,
        submissions.map((s) => withSamples([s], a.assignmentId)[0]),
      ),
    };
  });
}
async function exportMock(
  type: 'grades' | 'files',
  rows: StudentRow[],
  id: number,
) {
  if (type === 'grades') {
    const data = [
      ['MSSV', 'Họ tên', 'Lần nộp', 'Điểm', 'Trạng thái'],
      ...rows.map((r) => {
        const s = r.submissions[0];
        return [
          r.studentCode,
          r.fullName,
          s?.attemptNo,
          s?.grade?.score,
          s ? (s.grade?.status ?? 'Chưa chấm') : 'Chưa nộp',
        ];
      }),
    ];
    const csv = data
      .map((line) =>
        line
          .map((v) => '"' + String(v ?? '').replaceAll('"', '""') + '"')
          .join(','),
      )
      .join('\r\n');
    download(
      new Blob(['\uFEFF', csv], { type: 'text/csv;charset=utf-8' }),
      'bang-diem-mau-' + id + '.csv',
    );
  } else {
    const { zipSync } = await import('fflate');
    const files: Record<string, Uint8Array> = {};
    const cache = new Map<string, Uint8Array>();
    for (const r of rows)
      for (const s of r.submissions)
        for (const f of s.files) {
          if (!cache.has(f.downloadUrl)) {
            const res = await fetch(f.downloadUrl);
            if (
              !res.ok ||
              res.headers.get('content-type')?.includes('text/html')
            )
              throw Error('Không tải được tệp mẫu.');
            cache.set(f.downloadUrl, new Uint8Array(await res.arrayBuffer()));
          }
          files[r.studentCode + '/Lan-' + s.attemptNo + '/' + f.originalName] =
            cache.get(f.downloadUrl)!;
        }
    download(
      new Blob([new Uint8Array(zipSync(files, { level: 1 }))]),
      'bai-nop-mau-' + id + '.zip',
    );
  }
}
export default function PreviewSubmissions({
  assignment: a,
  empty,
}: {
  assignment: AssignmentDetailDto;
  empty: boolean;
}) {
  const rows = useMemo(() => (empty ? [] : buildRows(a)), [a, empty]);
  const service: GradingService = {
    preview: true,
    async save(id, input) {
      const data = grades(a.assignmentId);
      data[id] = { ...input, status: 'DRAFT', publishedAt: null };
      sessionStorage.setItem(key(a.assignmentId), JSON.stringify(data));
    },
    async publish(id) {
      const data = grades(a.assignmentId);
      const grade =
        data[id] ??
        rows.flatMap((r) => r.submissions).find((s) => s.submissionId === id)
          ?.grade;
      if (!grade) throw Error('Chưa có điểm nháp.');
      data[id] = {
        ...grade,
        status: 'PUBLISHED',
        publishedAt: new Date().toISOString(),
      };
      sessionStorage.setItem(key(a.assignmentId), JSON.stringify(data));
    },
    exportAll: (type, all) => exportMock(type, all, a.assignmentId),
  };
  return (
    <Submissions
      assignment={a}
      initialRows={rows}
      service={service}
      back={'/classes/' + a.classId + '?role=TEACHER'}
    />
  );
}
