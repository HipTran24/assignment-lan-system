import type { SubmissionDto } from '../mocks';
const samples: Record<
  string,
  Pick<SubmissionDto['files'][number], 'sizeBytes' | 'downloadUrl' | 'sha256'>
> = {
  'report-101.pdf': {
    sizeBytes: 48796,
    downloadUrl: '/samples/report-101.pdf',
    sha256: '0c74af505b89461e25d452c3bafd76debd40fc2abae2060e3a5dd29148d539e6',
  },
  'report-102.pdf': {
    sizeBytes: 46733,
    downloadUrl: '/samples/report-102.pdf',
    sha256: '2d78c79d7cbe5fef1e9086daaf501290b9fb30fa3a1d853b9b1240320f828fcd',
  },
  'report-105.pdf': {
    sizeBytes: 47670,
    downloadUrl: '/samples/report-105.pdf',
    sha256: '9282dc7a8b4187bb65d3cdd06c3b997158b5c35ca39e8dc7abced2919a95ef78',
  },
  'source-101.zip': {
    sizeBytes: 224,
    downloadUrl: '/samples/source-101.zip',
    sha256: '73702d9577c338eed2915ebe2921e59505b8cb9f0a2f286f4641932105d1185d',
  },
};
// Use local demo files only for the latest submission in the mock view.
export function withSamples(items: SubmissionDto[], id: number) {
  return items.map((item, index) =>
    index
      ? item
      : {
          ...item,
          files: item.files.map((file) => {
            const key = file.originalName.endsWith('.zip')
              ? 'source-' + id + '.zip'
              : 'report-' + id + '.pdf';
            return { ...file, ...samples[key] };
          }),
        },
  );
}
