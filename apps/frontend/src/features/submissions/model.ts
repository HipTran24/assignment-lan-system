import type { SubmissionDto, GradeDto } from '../../mocks';

export type StudentRow = {
  studentId: number;
  studentCode: string;
  fullName: string;
  submissions: SubmissionDto[];
};
export type GradeInput = Pick<GradeDto, 'score' | 'feedback'>;
export type ExportType = 'grades' | 'files';
export type GradingService = {
  save: (id: number, input: GradeInput) => Promise<void>;
  publish: (id: number) => Promise<void>;
  exportAll: (type: ExportType, rows: StudentRow[]) => Promise<void>;
  preview: boolean;
};
export const dateParts = (iso: string) => {
  const [day, time] = new Date(iso)
    .toLocaleString('sv-SE', { timeZone: 'Asia/Ho_Chi_Minh' })
    .split(' ');
  return [day.split('-').reverse().join('/'), time.slice(0, 5)];
};
export const formatScore = (n: number) => n.toFixed(2).replace('.', ',');
export const initials = (name: string) =>
  name
    .trim()
    .split(/\s+/)
    .slice(-2)
    .map((s) => s[0])
    .join('')
    .toUpperCase();
export function download(blob: Blob, name: string) {
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = name;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 30000);
}
export { errorText } from '../errorText';
