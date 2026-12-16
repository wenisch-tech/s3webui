// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { bytesToRead, columnStats, formatCell, openRangeBuffer, schemaList, summarize }
  from '../../main/frontend/parquet-reader.mjs';

const chunk = (name, statistics, size = 10) => ({
  meta_data: { path_in_schema: name.split('.'), codec: 'SNAPPY', num_values: 5n,
    total_compressed_size: BigInt(size), statistics }
});

const metadata = {
  num_rows: 10n,
  schema: [
    { name: 'root', num_children: 2 },
    { name: 'id', type: 'INT64', repetition_type: 'REQUIRED' },
    { name: 'address', num_children: 1, repetition_type: 'OPTIONAL' },
    { name: 'city', type: 'BYTE_ARRAY', converted_type: 'UTF8', repetition_type: 'OPTIONAL' }
  ],
  row_groups: [
    { num_rows: 5n, columns: [chunk('id', { min_value: 1n, max_value: 5n, null_count: 0n }, 100),
      chunk('address.city', { min_value: 'b', max_value: 'c', null_count: 1n })] },
    { num_rows: 5n, columns: [chunk('id', { min_value: 6n, max_value: 10n, null_count: 0n }, 200),
      chunk('address.city', { null_count: 5n })] }
  ]
};

test('summarises the footer', () => {
  assert.deepEqual(summarize(metadata, 1234), {
    rows: 10, rowGroups: 2, size: 1234, codecs: ['SNAPPY'], createdBy: '', keyValues: []
  });
});

test('lists nested fields with their depth', () => {
  assert.deepEqual(schemaList(metadata).map(field => [field.name, field.depth, field.nullable]),
    [['id', 0, false], ['address', 0, true], ['city', 1, true]]);
});

test('combines statistics over row groups', () => {
  assert.deepEqual(columnStats(metadata), [
    { name: 'id', min: 1n, max: 10n, nulls: 0 },
    { name: 'address.city', min: 'b', max: 'c', nulls: 6 }
  ]);
});

test('a row group without statistics leaves the value unknown', () => {
  const partial = { ...metadata, row_groups: [metadata.row_groups[0], { num_rows: 5n, columns: [chunk('id')] }] };
  assert.deepEqual(columnStats(partial)[0], { name: 'id', min: null, max: null, nulls: null });
});

test('counts only the selected columns of the row groups a page touches', () => {
  assert.equal(bytesToRead(metadata, ['id'], 0, 5), 100);
  assert.equal(bytesToRead(metadata, ['id'], 4, 6), 300);
  assert.equal(bytesToRead(metadata, ['address'], 5, 10), 10);
});

test('formats cells', () => {
  assert.equal(formatCell(null), 'null');
  assert.equal(formatCell(12n), '12');
  assert.equal(formatCell(new Date(0)), '1970-01-01T00:00:00.000Z');
  assert.equal(formatCell(new Uint8Array([0, 255])), '0x00ff');
  assert.equal(formatCell({ a: [1n] }), '{"a":["1"]}');
});

const rangeServer = (content, requests) => async (url, { headers }) => {
  requests.push(headers);
  const [first, last] = headers.Range.slice(6).split('-');
  const start = first === '' ? Math.max(0, content.length - Number(last)) : Number(first);
  const end = first === '' || last === '' ? content.length : Number(last) + 1;
  return new Response(content.slice(start, end), {
    status: 206,
    headers: { ETag: '"v1"', 'Content-Range': `bytes ${start}-${end - 1}/${content.length}` }
  });
};

test('reads the tail once and fetches only the requested ranges, tied to one version', async () => {
  const content = new Uint8Array(2_000_000).map((_, index) => index % 251);
  const requests = [];
  const buffer = await openRangeBuffer('/range', { fetchFn: rangeServer(content, requests) });

  assert.equal(buffer.byteLength, content.length);
  assert.deepEqual(new Uint8Array(await buffer.slice(-4)), content.slice(-4));
  assert.equal(requests.length, 1);
  assert.deepEqual(new Uint8Array(await buffer.slice(10, 14)), content.slice(10, 14));
  assert.deepEqual(requests[1], { Range: 'bytes=10-13', 'If-Match': '"v1"' });
});

test('reports a file that changed while open', async () => {
  const fetchFn = async () => new Response(null, { status: 412 });
  await assert.rejects(openRangeBuffer('/range', { fetchFn }), /changed/);
});
