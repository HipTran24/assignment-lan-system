import { unzipSync } from 'fflate';

const CODE_HEADERS = new Set([
  'mssv',
  'masv',
  'ma sv',
  'mã sv',
  'mã số sv',
  'ma so sv',
  'mã sinh viên',
  'ma sinh vien',
  'mã số sinh viên',
  'ma so sinh vien',
  'student code',
  'studentcode',
  'student_code',
  'student id',
]);

const FULL_NAME_HEADERS = new Set([
  'họ tên',
  'ho ten',
  'họ và tên',
  'ho va ten',
  'họ tên sv',
  'ho ten sv',
  'họ và tên sinh viên',
  'tên sinh viên',
  'fullname',
  'full name',
]);

const LAST_MIDDLE_HEADERS = new Set([
  'họ',
  'ho',
  'họ đệm',
  'ho dem',
  'họ lót',
  'ho lot',
  'họ và tên đệm',
  'ho va ten dem',
  'họ và chữ lót',
  'last name',
  'lastname',
]);

const FIRST_NAME_HEADERS = new Set([
  'tên',
  'ten',
  'tên sv',
  'ten sv',
  'first name',
  'firstname',
]);

const EMAIL_HEADERS = new Set([
  'email',
  'thư điện tử',
  'thu dien tu',
  'e-mail',
  'mail',
]);

function localName(el: Element): string {
  return el.localName || el.nodeName.replace(/^.*:/, '');
}

function parseXml(bytes: Uint8Array): Document {
  const xmlText = new TextDecoder('utf-8').decode(bytes);
  const doc = new DOMParser().parseFromString(xmlText, 'application/xml');
  if (doc.querySelector('parsererror')) {
    throw new Error('Cấu trúc tệp Excel (.xlsx) không hợp lệ.');
  }
  return doc;
}

function collectTextSkippingPhonetic(node: Element, parts: string[]): void {
  const name = localName(node);
  if (name === 'rPh') return;
  if (name === 't') {
    if (node.textContent) parts.push(node.textContent);
    return;
  }
  for (let i = 0; i < node.children.length; i++) {
    collectTextSkippingPhonetic(node.children[i], parts);
  }
}

function parseColumnIndex(ref: string | null, fallback: number): number {
  if (!ref) return fallback;
  let col = 0;
  let letters = 0;
  for (let i = 0; i < ref.length; i++) {
    const code = ref.charCodeAt(i);
    if (code >= 65 && code <= 90) {
      col = col * 26 + (code - 64);
      letters++;
    } else if (code >= 97 && code <= 122) {
      col = col * 26 + (code - 96);
      letters++;
    } else {
      break;
    }
  }
  return letters > 0 ? col - 1 : fallback;
}

function formatExcelNumber(raw: string): string {
  const trimmed = raw.trim();
  if (!trimmed) return '';
  if (/^[+-]?\d+$/.test(trimmed)) return trimmed;
  const num = Number(trimmed);
  if (Number.isFinite(num) && Number.isSafeInteger(num)) {
    return String(num);
  }
  if (/^[+-]?\d+\.0+$/.test(trimmed)) {
    return trimmed.replace(/\.0+$/, '');
  }
  return trimmed;
}

function resolveFirstSheetPath(entries: Record<string, Uint8Array>): string {
  const wbBytes = entries['xl/workbook.xml'];
  const relsBytes = entries['xl/_rels/workbook.xml.rels'];
  if (wbBytes && relsBytes) {
    try {
      const wbDoc = parseXml(wbBytes);
      const sheets = Array.from(wbDoc.getElementsByTagName('*')).filter(
        (el) => localName(el) === 'sheet',
      );
      let targetRid = '';
      for (const sheet of sheets) {
        const state = sheet.getAttribute('state') || '';
        if (state === 'hidden' || state === 'veryHidden') continue;
        const rid =
          sheet.getAttribute('r:id') ||
          sheet.getAttributeNS(
            'http://schemas.openxmlformats.org/officeDocument/2006/relationships',
            'id',
          ) ||
          '';
        if (rid) {
          targetRid = rid;
          break;
        }
      }
      if (targetRid) {
        const relDoc = parseXml(relsBytes);
        const rels = Array.from(relDoc.getElementsByTagName('*')).filter(
          (el) => localName(el) === 'Relationship',
        );
        for (const rel of rels) {
          if (rel.getAttribute('Id') === targetRid) {
            const rawTarget = (rel.getAttribute('Target') || '').replace(
              /^\/+/,
              '',
            );
            const normalized = rawTarget.startsWith('xl/')
              ? rawTarget
              : `xl/${rawTarget}`;
            if (entries[normalized]) return normalized;
          }
        }
      }
    } catch {
      // Fallback sang xl/worksheets/sheet1.xml
    }
  }

  if (entries['xl/worksheets/sheet1.xml']) {
    return 'xl/worksheets/sheet1.xml';
  }
  const sheetKey = Object.keys(entries)
    .filter((k) => k.startsWith('xl/worksheets/sheet') && k.endsWith('.xml'))
    .sort()[0];
  return sheetKey || 'xl/worksheets/sheet1.xml';
}

function normalizeHeader(raw: string): string {
  return raw
    .trim()
    .toLowerCase()
    .replace(/[*:()[\]]/g, '')
    .replace(/\s+/g, ' ')
    .trim();
}

/**
 * Giai nen va trich xuat danh sach sinh vien tu tep Excel .xlsx ngay tren trinh duyet
 * (su dung fflate + DOMParser, 0 KB thu vien moi, 100% offline LAN).
 */
export async function parseXlsxFileToTsv(file: File): Promise<string> {
  const buffer = new Uint8Array(await file.arrayBuffer());
  let entries: Record<string, Uint8Array>;
  try {
    entries = unzipSync(buffer);
  } catch {
    throw new Error(
      'Không đọc được tệp .xlsx (nếu đang dùng định dạng .xls cũ, vui lòng lưu lại dưới dạng .xlsx hoặc .csv).',
    );
  }

  const sharedStrings: string[] = [];
  if (entries['xl/sharedStrings.xml']) {
    const sstDoc = parseXml(entries['xl/sharedStrings.xml']);
    const siList = Array.from(sstDoc.getElementsByTagName('*')).filter(
      (el) => localName(el) === 'si',
    );
    for (const si of siList) {
      const parts: string[] = [];
      collectTextSkippingPhonetic(si, parts);
      sharedStrings.push(parts.join(''));
    }
  }

  const sheetPath = resolveFirstSheetPath(entries);
  const sheetBytes = entries[sheetPath];
  if (!sheetBytes) {
    throw new Error('Không tìm thấy dữ liệu trang tính trong tệp .xlsx.');
  }

  const sheetDoc = parseXml(sheetBytes);
  const rowElements = Array.from(sheetDoc.getElementsByTagName('*')).filter(
    (el) => localName(el) === 'row',
  );

  const grid: string[][] = [];
  for (const rowEl of rowElements) {
    const cellsByCol = new Map<number, string>();
    let maxCol = -1;
    let nextCol = 0;

    for (let i = 0; i < rowEl.children.length; i++) {
      const cellEl = rowEl.children[i];
      if (localName(cellEl) !== 'c') continue;
      const colIdx = parseColumnIndex(cellEl.getAttribute('r'), nextCol);
      nextCol = colIdx + 1;

      const type = cellEl.getAttribute('t') || '';
      let val = '';
      if (type === 'inlineStr') {
        const parts: string[] = [];
        for (let j = 0; j < cellEl.children.length; j++) {
          if (localName(cellEl.children[j]) === 'is') {
            collectTextSkippingPhonetic(cellEl.children[j], parts);
          }
        }
        val = parts.join('');
      } else if (type !== 'e') {
        let rawV = '';
        for (let j = 0; j < cellEl.children.length; j++) {
          if (localName(cellEl.children[j]) === 'v') {
            rawV = cellEl.children[j].textContent ?? '';
            break;
          }
        }
        if (type === 's') {
          const idx = Number.parseInt(rawV.trim(), 10);
          val =
            Number.isInteger(idx) && idx >= 0 && idx < sharedStrings.length
              ? sharedStrings[idx]
              : '';
        } else if (type === 'str' || type === 'b') {
          val = rawV;
        } else {
          val = formatExcelNumber(rawV);
        }
      }

      const trimmed = val.trim();
      if (trimmed) {
        cellsByCol.set(colIdx, trimmed);
        if (colIdx > maxCol) maxCol = colIdx;
      }
    }

    if (maxCol >= 0) {
      const rowArr: string[] = [];
      for (let c = 0; c <= maxCol; c++) {
        rowArr.push(cellsByCol.get(c) ?? '');
      }
      grid.push(rowArr);
    }
  }

  if (grid.length === 0) {
    return '';
  }

  let headerRowIdx = -1;
  let codeCol = -1;
  let fullNameCol = -1;
  let lastMiddleCol = -1;
  let firstNameCol = -1;
  let emailCol = -1;

  const scanLimit = Math.min(grid.length, 25);
  for (let r = 0; r < scanLimit; r++) {
    const row = grid[r];
    let cCode = -1;
    let cFull = -1;
    let cLast = -1;
    let cFirst = -1;
    let cEmail = -1;

    for (let c = 0; c < row.length; c++) {
      const norm = normalizeHeader(row[c]);
      if (!norm) continue;
      if (cCode < 0 && CODE_HEADERS.has(norm)) cCode = c;
      else if (cFull < 0 && FULL_NAME_HEADERS.has(norm)) cFull = c;
      else if (cLast < 0 && LAST_MIDDLE_HEADERS.has(norm)) cLast = c;
      else if (cFirst < 0 && FIRST_NAME_HEADERS.has(norm)) cFirst = c;
      else if (cEmail < 0 && EMAIL_HEADERS.has(norm)) cEmail = c;
    }

    if (cCode >= 0 && (cFull >= 0 || cLast >= 0 || cFirst >= 0)) {
      headerRowIdx = r;
      codeCol = cCode;
      fullNameCol = cFull;
      lastMiddleCol = cLast;
      firstNameCol = cFirst;
      emailCol = cEmail;
      break;
    }
  }

  const lines: string[] = [];
  if (headerRowIdx >= 0) {
    for (let r = headerRowIdx + 1; r < grid.length; r++) {
      const row = grid[r];
      const code = (row[codeCol] ?? '').trim();
      if (!code) continue;

      let fullName = '';
      if (lastMiddleCol >= 0 && firstNameCol >= 0) {
        fullName = `${row[lastMiddleCol] ?? ''} ${row[firstNameCol] ?? ''}`.trim();
      } else if (fullNameCol >= 0) {
        fullName = (row[fullNameCol] ?? '').trim();
        if (firstNameCol >= 0 && firstNameCol !== fullNameCol && row[firstNameCol]) {
          fullName = `${fullName} ${row[firstNameCol]}`.trim();
        }
      } else {
        fullName = (
          row[lastMiddleCol >= 0 ? lastMiddleCol : firstNameCol] ?? ''
        ).trim();
      }

      if (!fullName) continue;
      const cleanName = fullName.replace(/\s+/g, ' ');
      const email = emailCol >= 0 ? (row[emailCol] ?? '').trim() : '';
      lines.push(email ? `${code}\t${cleanName}\t${email}` : `${code}\t${cleanName}`);
    }
    return lines.join('\n');
  }

  for (const row of grid) {
    const nonEmpty = row
      .map((cell) => cell.trim().replace(/\s+/g, ' '))
      .filter(Boolean);
    if (nonEmpty.length >= 2) {
      lines.push(nonEmpty.join('\t'));
    }
  }
  return lines.join('\n');
}
