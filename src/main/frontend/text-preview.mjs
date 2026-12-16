// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// Preview of text and PDF objects. Text is read through the range endpoint, only as far as it is
// shown. Everything from a file is untrusted and only ever set as text.

import { formatObjectSize } from './bucket-search.mjs';
import { previewPath } from './image-preview.mjs';
import { rangePath } from './parquet-view.mjs';
import { addRowPreview } from './row-preview.mjs';

export const TEXT_LIMIT = 1024 * 1024;
export const TABLE_ROWS = 500;
const TEXT = /\.(txt|log|json|ndjson|csv|tsv|ya?ml|xml|md|ini|conf|properties|toml|sql|sh|py|js|ts|java|html|css|env)$/i;

export function previewKind(name) {
  if (/\.pdf$/i.test(name || '')) return 'pdf';
  return TEXT.test(name || '') ? 'text' : null;
}

/** UTF-8 text of the first bytes of a file, or null if they are not text. */
export function decodeText(bytes, truncated) {
  if (bytes.includes(0)) return null;
  // With stream set, a character cut off at the end is held back instead of shown as garbage.
  return new TextDecoder().decode(bytes, { stream: truncated });
}

export async function readText(url, size, { fetchFn = (...args) => fetch(...args) } = {}) {
  if (size === 0) return { text: '', truncated: false };
  const response = await fetchFn(url, { headers: { Range: `bytes=0-${TEXT_LIMIT - 1}` } });
  // A file emptied since the listing was made has no first byte to give.
  if (response.status === 416) return { text: '', truncated: false };
  if (response.status !== 206) throw new Error(`The file could not be read (HTTP ${response.status}).`);
  const total = Number(response.headers.get('Content-Range')?.split('/')[1]);
  const bytes = new Uint8Array(await response.arrayBuffer());
  const truncated = total > bytes.length;
  return { text: decodeText(bytes, truncated), truncated };
}

/** Indented JSON, or the text as it is when it does not parse. */
export function prettyJson(text) {
  try {
    return JSON.stringify(JSON.parse(text), null, 2);
  } catch {
    return text;
  }
}

/** The first {@code limit} rows of delimited text; quoted fields may hold delimiters and line breaks. */
export function parseDelimited(text, delimiter, limit = TABLE_ROWS) {
  const rows = [];
  let row = [];
  let field = '';
  let quoted = false;
  const endRow = () => {
    row.push(field);
    rows.push(row);
    row = [];
    field = '';
  };
  for (let i = 0; i < text.length && rows.length < limit; i++) {
    const char = text[i];
    if (quoted) {
      if (char !== '"') field += char;
      else if (text[i + 1] === '"') field += text[++i];
      else quoted = false;
    } else if (char === '"' && field === '') quoted = true;
    else if (char === delimiter) {
      row.push(field);
      field = '';
    } else if (char === '\n') endRow();
    else if (char !== '\r' || text[i + 1] !== '\n') field += char;
  }
  if (rows.length < limit && (field !== '' || row.length)) endRow();
  return rows;
}

/**
 * The separator of a CSV file: comma, semicolon (usual where the comma is the decimal mark), tab or
 * pipe. The one that splits the heading and gives most of the first rows as many fields wins.
 */
export function detectDelimiter(text) {
  let best = { delimiter: ',', matching: 0, columns: 1 };
  for (const delimiter of [',', ';', '\t', '|']) {
    const rows = parseDelimited(text, delimiter, 20);
    const columns = rows[0]?.length ?? 0;
    const matching = rows.filter(row => row.length === columns).length;
    if (columns > 1 && (matching > best.matching || (matching === best.matching && columns > best.columns))) {
      best = { delimiter, matching, columns };
    }
  }
  return best.delimiter;
}

export function enhancePreviewRow(row, { open, doc = document }) {
  const { objectKey: key, objectDirectory, objectSize } = row.dataset;
  const kind = objectDirectory === 'true' ? null : previewKind(key);
  if (!kind) return;
  addRowPreview(row, {
    title: 'Preview', icon: 'eye', doc,
    open: () => open(kind, key, Number(objectSize))
  });
}

/** Controller of the text and PDF dialogs in bucket.html. */
export function createPreviewDialogs({ bucket, appUrl, openDialog, doc = document, win = window }) {
  const byId = id => doc.getElementById(id);
  // Answers for a file that is no longer shown are dropped.
  let request = 0;
  let shown = null;

  const element = (tag, text) => {
    const node = doc.createElement(tag);
    if (text !== undefined) node.textContent = text;
    return node;
  };

  const header = (kind, key) => {
    byId(`${kind}PreviewTitle`).textContent = key.slice(key.lastIndexOf('/') + 1);
    byId(`${kind}PreviewDownload`).href =
      appUrl(`/api/buckets/${encodeURIComponent(bucket)}/objects/download?${new URLSearchParams({ key })}`);
  };

  const note = (id, message, error = false) => {
    const box = byId(id);
    box.textContent = message;
    box.className = error ? 'alert alert-error mb-2' : 'field-help mb-2';
    box.classList.toggle('hidden', !message);
  };

  const render = raw => {
    const { text, delimiter } = shown;
    const body = byId('textPreviewBody');
    const toggle = byId('textPreviewRaw');
    toggle.classList.toggle('hidden', !delimiter);
    toggle.textContent = raw ? 'Show as table' : 'Show raw text';
    toggle.onclick = () => render(!raw);
    if (!delimiter || raw) {
      const pre = element('pre', shown.display);
      pre.className = 'text-preview';
      body.replaceChildren(pre);
      return;
    }
    const [head = [], ...rows] = parseDelimited(text, delimiter, TABLE_ROWS + 1);
    const table = element('table');
    table.className = 'parquet-table';
    const headings = table.createTHead().insertRow();
    head.forEach(name => headings.append(element('th', name)));
    const content = table.createTBody();
    rows.forEach(cells => content.insertRow().append(...cells.map(value => {
      const cell = element('td', value);
      cell.title = value;
      return cell;
    })));
    body.replaceChildren(table);
  };

  const openText = async (key, size) => {
    const current = ++request;
    header('text', key);
    byId('textPreviewBody').replaceChildren();
    byId('textPreviewRaw').classList.add('hidden');
    note('textPreviewStatus', 'Reading file…');
    openDialog('textPreviewModal');
    try {
      const { text, truncated } = await readText(appUrl(rangePath(bucket, key)), size);
      if (current !== request) return;
      if (text === null) return note('textPreviewStatus', 'This is a binary file and cannot be shown as text.', true);
      if (!text) return note('textPreviewStatus', 'The file is empty.');
      const extension = key.slice(key.lastIndexOf('.') + 1).toLowerCase();
      const delimiter = extension === 'csv' ? detectDelimiter(text) : { tsv: '\t' }[extension];
      const display = extension === 'json' && !truncated ? prettyJson(text) : text;
      shown = { text, display, delimiter };
      render(false);
      const limits = [];
      if (truncated) limits.push(`Showing the first ${formatObjectSize(TEXT_LIMIT)}.`);
      if (delimiter && parseDelimited(text, delimiter, TABLE_ROWS + 2).length > TABLE_ROWS + 1) {
        limits.push(`The table shows the first ${TABLE_ROWS} rows.`);
      }
      note('textPreviewStatus', limits.join(' '));
    } catch (error) {
      if (current === request) note('textPreviewStatus', error.message, true);
    }
  };

  const openPdf = key => {
    header('pdf', key);
    // The desktop WebView and some mobile browsers cannot show a PDF inside a page.
    const viewer = win.navigator.pdfViewerEnabled === true;
    note('pdfPreviewStatus', viewer ? '' : 'PDF files cannot be shown here. Download the file to open it.');
    const frame = byId('pdfPreviewFrame');
    frame.classList.toggle('hidden', !viewer);
    if (viewer) frame.src = appUrl(previewPath(bucket, key));
    openDialog('pdfPreviewModal');
  };

  return {
    open: (kind, key, size) => (kind === 'pdf' ? openPdf(key) : openText(key, size)),
    reset: () => {
      request++;
      shown = null;
      byId('textPreviewBody').replaceChildren();
      byId('pdfPreviewFrame').removeAttribute('src');
    }
  };
}
