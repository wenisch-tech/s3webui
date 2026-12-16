// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// Library-independent parts of the Parquet inspection: fetching byte ranges and turning the file's
// footer metadata into what the dialog shows. Metadata field names follow the Parquet specification.

const FOOTER_BYTES = 512 * 1024;

/** An AsyncBuffer ({ byteLength, slice }) over the range endpoint, tied to one version of the object. */
export async function openRangeBuffer(url, { fetchFn = (...args) => fetch(...args) } = {}) {
  let etag = null;
  const read = async range => {
    const headers = { Range: `bytes=${range}` };
    if (etag) headers['If-Match'] = etag;
    const response = await fetchFn(url, { headers });
    if (response.status === 412) throw new Error('The file changed while it was open. Close and open it again.');
    if (response.status !== 206) throw new Error(`The file could not be read (HTTP ${response.status}).`);
    etag ??= response.headers.get('ETag');
    return {
      total: Number(response.headers.get('Content-Range')?.split('/')[1]),
      data: await response.arrayBuffer()
    };
  };

  // The footer sits at the end, so the first request also tells the size.
  const tail = await read(`-${FOOTER_BYTES}`);
  const tailStart = tail.total - tail.data.byteLength;
  return {
    byteLength: tail.total,
    async slice(start, end = tail.total) {
      const from = start < 0 ? tail.total + start : start;
      if (from >= tailStart) return tail.data.slice(from - tailStart, end - tailStart);
      return (await read(`${from}-${end - 1}`)).data;
    }
  };
}

const chunks = metadata => metadata.row_groups.flatMap(group => group.columns.map(column => column.meta_data));

export function summarize(metadata, byteLength) {
  return {
    rows: Number(metadata.num_rows),
    rowGroups: metadata.row_groups.length,
    size: byteLength,
    codecs: [...new Set(chunks(metadata).map(chunk => chunk.codec))],
    createdBy: metadata.created_by ?? '',
    keyValues: (metadata.key_value_metadata ?? []).map(({ key, value }) => [key, value ?? ''])
  };
}

/** The flat, depth-first schema of the footer as rows with their nesting depth. The root is left out. */
export function schemaList(metadata) {
  const [root, ...elements] = metadata.schema;
  const open = [root.num_children];
  return elements.map(element => {
    const depth = open.length - 1;
    open[depth] -= 1;
    if (element.num_children) open.push(element.num_children);
    while (open.length && open.at(-1) === 0) open.pop();
    return {
      name: element.name,
      depth,
      type: element.type ?? 'group',
      logicalType: element.logical_type?.type ?? element.converted_type ?? '',
      nullable: element.repetition_type === 'OPTIONAL',
      repeated: element.repetition_type === 'REPEATED'
    };
  });
}

export const topLevelColumns = metadata =>
  schemaList(metadata).filter(field => field.depth === 0).map(field => field.name);

/** Min, max and null count per leaf column; null where any row group does not record the value. */
export function columnStats(metadata) {
  const byColumn = new Map();
  for (const chunk of chunks(metadata)) {
    const name = chunk.path_in_schema.join('.');
    if (!byColumn.has(name)) byColumn.set(name, []);
    byColumn.get(name).push({ ...chunk.statistics, values: chunk.num_values });
  }
  return [...byColumn].map(([name, groups]) => {
    const nulls = groups.every(group => group.null_count != null)
      ? groups.reduce((sum, group) => sum + Number(group.null_count), 0) : null;
    // A row group holding only nulls has no minimum, and that does not make the file's one unknown.
    const withValues = groups.filter(group => group.null_count == null
      || Number(group.null_count) < Number(group.values));
    const extreme = (key, fallback, wins) => {
      const values = withValues.map(group => group[key] ?? group[fallback]);
      if (!values.length || values.some(value => value == null)) return null;
      return values.reduce((best, value) => (wins(value, best) ? value : best));
    };
    return {
      name,
      min: extreme('min_value', 'min', (a, b) => a < b),
      max: extreme('max_value', 'max', (a, b) => a > b),
      nulls
    };
  });
}

/** Compressed bytes that reading these top-level columns for rows [start, end) transfers. */
export function bytesToRead(metadata, columns, start, end) {
  const wanted = new Set(columns);
  let first = 0;
  let total = 0;
  for (const group of metadata.row_groups) {
    const next = first + Number(group.num_rows);
    if (next > start && first < end) {
      for (const { meta_data: chunk } of group.columns) {
        if (wanted.has(chunk.path_in_schema[0])) total += Number(chunk.total_compressed_size);
      }
    }
    first = next;
  }
  return total;
}

const jsonValue = (key, value) => {
  if (typeof value === 'bigint') return value.toString();
  if (value instanceof Uint8Array) return hex(value);
  return value;
};

const hex = bytes => {
  const shown = [...bytes.slice(0, 32)].map(byte => byte.toString(16).padStart(2, '0')).join('');
  return `0x${shown}${bytes.length > 32 ? '…' : ''}`;
};

export function formatCell(value) {
  if (value === null || value === undefined) return 'null';
  if (value instanceof Date) return Number.isNaN(value.getTime()) ? 'invalid date' : value.toISOString();
  if (value instanceof Uint8Array) return hex(value);
  if (typeof value === 'object') return JSON.stringify(value, jsonValue);
  return String(value);
}
