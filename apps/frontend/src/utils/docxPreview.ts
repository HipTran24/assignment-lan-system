import { unzipSync } from 'fflate';

export type DocxBlock =
  | { kind: 'paragraph'; text: string; heading?: boolean }
  | { kind: 'table'; rows: string[][] };

function findElementsByLocalName(root: ParentNode, localName: string): Element[] {
  const result: Element[] = [];
  const all = root.querySelectorAll('*');
  for (let i = 0; i < all.length; i++) {
    const el = all[i];
    if (el.localName === localName || el.tagName === `w:${localName}`) {
      result.push(el);
    }
  }
  return result;
}

function extractParagraphText(pEl: Element): string {
  let out = '';
  const walk = (node: Node) => {
    if (node.nodeType === Node.ELEMENT_NODE) {
      const el = node as Element;
      const name = el.localName || el.tagName;
      if (name === 't' || name === 'w:t') {
        out += el.textContent ?? '';
        return;
      }
      if (name === 'tab' || name === 'w:tab') {
        out += '\t';
        return;
      }
      if (name === 'br' || name === 'w:br' || name === 'cr' || name === 'w:cr') {
        out += '\n';
        return;
      }
    }
    for (let i = 0; i < node.childNodes.length; i++) {
      walk(node.childNodes[i]);
    }
  };
  walk(pEl);
  return out.replace(/\u00A0/g, ' ').trim();
}

function isHeadingParagraph(pEl: Element): boolean {
  const styles = findElementsByLocalName(pEl, 'pStyle');
  for (const st of styles) {
    const val = (
      st.getAttribute('w:val') ??
      st.getAttribute('val') ??
      ''
    ).toLowerCase();
    if (val.startsWith('heading') || val.startsWith('title')) {
      return true;
    }
  }
  return false;
}

/**
 * Trích xuất nội dung văn bản & bảng biểu từ tệp Word (.docx) hoàn toàn offline trên trình duyệt.
 */
export function parseDocxBuffer(buffer: ArrayBuffer): DocxBlock[] {
  const entries = unzipSync(new Uint8Array(buffer));
  const docBytes = entries['word/document.xml'];
  if (!docBytes) {
    throw new Error('Không tìm thấy nội dung văn bản trong tệp .docx.');
  }

  const xml = new TextDecoder('utf-8').decode(docBytes);
  const doc = new DOMParser().parseFromString(xml, 'application/xml');
  const body = findElementsByLocalName(doc, 'body')[0];
  if (!body) {
    return [];
  }

  const blocks: DocxBlock[] = [];
  for (let i = 0; i < body.children.length; i++) {
    const child = body.children[i];
    const name = child.localName || child.tagName;
    if (name === 'p' || name === 'w:p') {
      const text = extractParagraphText(child);
      if (text) {
        blocks.push({
          kind: 'paragraph',
          text,
          heading: isHeadingParagraph(child),
        });
      }
    } else if (name === 'tbl' || name === 'w:tbl') {
      const rows: string[][] = [];
      for (let r = 0; r < child.children.length; r++) {
        const rowEl = child.children[r];
        const rName = rowEl.localName || rowEl.tagName;
        if (rName !== 'tr' && rName !== 'w:tr') continue;
        const cells: string[] = [];
        for (let c = 0; c < rowEl.children.length; c++) {
          const cellEl = rowEl.children[c];
          const cName = cellEl.localName || cellEl.tagName;
          if (cName !== 'tc' && cName !== 'w:tc') continue;
          const cellParagraphs = findElementsByLocalName(cellEl, 'p')
            .map(extractParagraphText)
            .filter(Boolean);
          cells.push(cellParagraphs.join('\n'));
        }
        if (cells.some(Boolean)) {
          rows.push(cells);
        }
      }
      if (rows.length > 0) {
        blocks.push({ kind: 'table', rows });
      }
    }
  }

  return blocks;
}
