// The "inspect" dialog for Parquet objects: a page of rows, schema with statistics, and file facts.
// Everything from the file is untrusted and only ever set as text.

import { formatObjectSize } from './bucket-search.mjs';
import { bytesToRead, columnStats, formatCell, schemaList, summarize, topLevelColumns }
  from './parquet-reader.mjs';

export const PAGE_SIZE = 50;
const DEFAULT_COLUMNS = 20;
const CONFIRM_BYTES = 50 * 1024 * 1024;

export const isParquet = name => /\.parquet$/i.test(name || '');

export const rangePath = (bucket, key) =>
  `/api/buckets/${encodeURIComponent(bucket)}/objects/range?${new URLSearchParams({ key })}`;

/** Adds the inspect button and clickable name to a Parquet row, like image rows get their preview. */
export function enhanceParquetRow(row, { open, doc = document }) {
  const { objectKey: key, objectName, objectDirectory } = row.dataset;
  if (objectDirectory === 'true' || !isParquet(key)) return;
  const fileName = key.slice(key.lastIndexOf('/') + 1) || objectName;

  const actions = row.cells[4]?.querySelector('div');
  if (actions) {
    const button = doc.createElement('button');
    button.type = 'button';
    button.className = 'btn-icon';
    button.title = 'Inspect';
    button.setAttribute('aria-label', `Inspect ${fileName}`);
    button.addEventListener('click', () => open(key));
    const icon = doc.createElement('i');
    icon.setAttribute('data-icon', 'table-cells');
    button.append(icon);
    actions.prepend(button);
  }

  const label = row.cells[1]?.firstElementChild?.lastElementChild;
  if (!label) return;
  label.className = `${label.className || ''} parquet-name`.trim();
  label.addEventListener('click', () => open(key));
}

/** Controller of the dialog in bucket.html. {@code openSource(key)} resolves to the opened file. */
export function createParquetView({ openSource, doc = document }) {
  const byId = id => doc.getElementById(id);
  let source = null;
  let selected = [];
  let start = 0;
  // Answers for a file or page that is no longer shown are dropped.
  let request = 0;

  const element = (tag, text, className) => {
    const node = doc.createElement(tag);
    if (text !== undefined) node.textContent = text;
    if (className) node.className = className;
    return node;
  };

  const table = (headings, rows) => {
    const node = element('table', undefined, 'parquet-table');
    const head = node.createTHead().insertRow();
    headings.forEach(heading => head.append(element('th', heading)));
    const body = node.createTBody();
    rows.forEach(cells => body.insertRow().append(...cells));
    return node;
  };

  const status = (message, { error = false, action } = {}) => {
    const box = byId('parquetStatus');
    box.replaceChildren(element('span', message));
    if (action) {
      const button = element('button', action.label, 'btn-secondary');
      button.type = 'button';
      button.addEventListener('click', action.run);
      box.append(button);
    }
    box.className = `parquet-status ${error ? 'alert alert-error' : 'field-help'}`;
    box.classList.toggle('hidden', !message);
  };

  const tab = name => {
    doc.querySelectorAll('[data-parquet-tab]').forEach(button => {
      const active = button.dataset.parquetTab === name;
      button.classList.toggle('active', active);
      button.setAttribute('aria-selected', String(active));
    });
    doc.querySelectorAll('[data-parquet-panel]').forEach(panel =>
      panel.classList.toggle('hidden', panel.dataset.parquetPanel !== name));
  };

  const pager = () => {
    const total = source ? Number(source.metadata.num_rows) : 0;
    const end = Math.min(start + PAGE_SIZE, total);
    byId('parquetRange').textContent = total ? `Rows ${start + 1}–${end} of ${total}` : 'No rows';
    byId('parquetPrevious').disabled = start === 0;
    byId('parquetNext').disabled = end >= total;
  };

  const showRows = async (confirmed = false) => {
    const current = ++request;
    const { metadata } = source;
    const columns = [...selected];
    const end = Math.min(start + PAGE_SIZE, Number(metadata.num_rows));
    const panel = byId('parquetRows');
    panel.replaceChildren();
    pager();
    if (!columns.length) return status('Select at least one column.');
    if (end <= start) return status('');

    const bytes = bytesToRead(metadata, columns, start, end);
    if (bytes > CONFIRM_BYTES && !confirmed) {
      return status(`Showing these rows downloads up to ${formatObjectSize(bytes)}. Fewer columns need less.`,
        { action: { label: 'Load anyway', run: () => showRows(true) } });
    }
    status('Loading rows…');
    try {
      const rows = await source.readRows(columns, start, end);
      if (current !== request) return;
      panel.replaceChildren(table(columns, rows.map(row => columns.map(column => {
        const value = row[column];
        const text = formatCell(value);
        const cell = element('td', text, value === null || value === undefined ? 'parquet-null' : '');
        cell.title = text;
        return cell;
      }))));
      status('');
    } catch (error) {
      if (current === request) status(error.message, { error: true });
    }
  };

  const columnPicker = names => {
    const boxes = names.map(name => {
      const input = element('input', undefined, 'obj-check');
      input.type = 'checkbox';
      input.checked = selected.includes(name);
      input.addEventListener('change', () => {
        selected = names.filter(other => (other === name ? input.checked : selected.includes(other)));
        byId('parquetColumnCount').textContent = `Columns (${selected.length} of ${names.length})`;
        showRows();
      });
      const label = element('label', undefined, 'parquet-column');
      label.append(input, element('span', name));
      return label;
    });
    byId('parquetColumnCount').textContent = `Columns (${selected.length} of ${names.length})`;
    byId('parquetColumnList').replaceChildren(...boxes);
  };

  const showSchema = metadata => {
    const stats = new Map(columnStats(metadata).map(column => [column.name, column]));
    const path = [];
    const known = value => (value === null || value === undefined ? 'not recorded' : formatCell(value));
    const rows = schemaList(metadata).map(field => {
      path.length = field.depth;
      path.push(field.name);
      const column = field.type === 'group' ? null : stats.get(path.join('.'));
      const name = element('td', field.name);
      name.style.paddingLeft = `${0.75 + field.depth}rem`;
      const type = [field.type, field.logicalType].filter(Boolean).join(' · ');
      const mode = field.repeated ? 'repeated' : field.nullable ? 'optional' : 'required';
      return [name, element('td', type), element('td', mode),
        ...['min', 'max', 'nulls'].map(key => element('td', column ? known(column[key]) : ''))];
    });
    byId('parquetSchema').replaceChildren(table(['Column', 'Type', 'Mode', 'Min', 'Max', 'Nulls'], rows));
  };

  const showInfo = (metadata, size) => {
    const info = summarize(metadata, size);
    const facts = [['Rows', String(info.rows)], ['Row groups', String(info.rowGroups)],
      ['File size', formatObjectSize(info.size)], ['Compression', info.codecs.join(', ')],
      ['Written by', info.createdBy], ...info.keyValues];
    byId('parquetInfo').replaceChildren(table(['Property', 'Value'],
      facts.map(([name, value]) => [element('td', name), element('td', value, 'parquet-value')])));
  };

  const reset = () => {
    request++;
    source = null;
    start = 0;
    ['parquetRows', 'parquetSchema', 'parquetInfo', 'parquetColumnList']
      .forEach(id => byId(id).replaceChildren());
    byId('parquetColumnCount').textContent = 'Columns';
    pager();
  };

  const open = async key => {
    reset();
    const current = ++request;
    tab('rows');
    status('Reading file…');
    try {
      const opened = await openSource(key);
      if (current !== request) return;
      source = opened;
      const names = topLevelColumns(source.metadata);
      selected = names.slice(0, DEFAULT_COLUMNS);
      columnPicker(names);
      showSchema(source.metadata);
      showInfo(source.metadata, source.size);
      await showRows();
    } catch (error) {
      if (current === request) status(error.message, { error: true });
    }
  };

  const page = direction => {
    if (!source) return;
    start = Math.max(0, start + direction * PAGE_SIZE);
    showRows();
  };

  doc.querySelectorAll('[data-parquet-tab]').forEach(button =>
    button.addEventListener('click', () => tab(button.dataset.parquetTab)));
  byId('parquetPrevious').addEventListener('click', () => page(-1));
  byId('parquetNext').addEventListener('click', () => page(1));

  return { open, reset };
}
