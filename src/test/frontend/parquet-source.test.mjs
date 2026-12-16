// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// Reads real Parquet files, written in memory, through the same code the dialog uses.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import zlib from 'node:zlib';
import { parquetWriteBuffer } from 'hyparquet-writer';
import { openParquet } from '../../main/frontend/parquet-source.mjs';
import { columnStats, formatCell, summarize } from '../../main/frontend/parquet-reader.mjs';
import { isParquet, rangePath } from '../../main/frontend/parquet-view.mjs';

const ROWS = 100_000;
const columns = () => [
  { name: 'id', data: Array.from({ length: ROWS }, (_, i) => BigInt(i)), type: 'INT64' },
  { name: 'name', data: Array.from({ length: ROWS }, (_, i) => (i % 2 ? null : `row ${i}`)), type: 'STRING' },
  { name: 'seen', data: Array.from({ length: ROWS }, () => new Date(0)), type: 'TIMESTAMP' },
  { name: 'tags', data: Array.from({ length: ROWS }, () => ({ a: 1 })), type: 'JSON' }
];

function serve(file) {
  const content = new Uint8Array(file);
  const transferred = { bytes: 0 };
  const fetchFn = async (url, { headers }) => {
    const [first, last] = headers.Range.slice(6).split('-');
    const start = first === '' ? Math.max(0, content.length - Number(last)) : Number(first);
    const end = first === '' || last === '' ? content.length : Math.min(content.length, Number(last) + 1);
    transferred.bytes += end - start;
    return new Response(content.slice(start, end), {
      status: 206,
      headers: { ETag: '"v1"', 'Content-Range': `bytes ${start}-${end - 1}/${content.length}` }
    });
  };
  return { fetchFn, transferred, size: content.length };
}

const write = options => parquetWriteBuffer({ columnData: columns(), rowGroupSize: 10_000, ...options });

const codecs = {
  UNCOMPRESSED: {},
  SNAPPY: {},
  GZIP: { compressors: { GZIP: input => zlib.gzipSync(input) } },
  ZSTD: { compressors: { ZSTD: input => zlib.zstdCompressSync(input) } },
  BROTLI: { compressors: { BROTLI: input => zlib.brotliCompressSync(input) } }
};

for (const [codec, options] of Object.entries(codecs)) {
  test(`reads a page of a ${codec} file`, async () => {
    const source = await openParquet('/range', serve(write({ codec, ...options })));
    assert.deepEqual(summarize(source.metadata, source.size).codecs, [codec]);
    const rows = await source.readRows(['id', 'name', 'seen', 'tags'], 25_000, 25_002);
    assert.deepEqual(rows.map(row => formatCell(row.id)), ['25000', '25001']);
    assert.deepEqual(rows.map(row => formatCell(row.name)), ['row 25000', 'null']);
    assert.equal(formatCell(rows[0].seen), '1970-01-01T00:00:00.000Z');
    assert.equal(formatCell(rows[0].tags), '{"a":1}');
  });
}

test('a page of one column transfers only a part of a large file', async () => {
  const server = serve(write({ codec: 'UNCOMPRESSED' }));
  const source = await openParquet('/range', server);
  await source.readRows(['id'], 0, 50);
  assert.ok(server.size > 1_000_000, `size ${server.size}`);
  assert.ok(server.transferred.bytes < server.size / 2, `${server.transferred.bytes} of ${server.size}`);
});

test('statistics of a written file', async () => {
  const source = await openParquet('/range', serve(write({})));
  const [id, name] = columnStats(source.metadata);
  assert.deepEqual(id, { name: 'id', min: 0n, max: BigInt(ROWS - 1), nulls: 0 });
  assert.equal(name.nulls, ROWS / 2);
});

test('recognises Parquet keys and builds the range path', () => {
  assert.equal(isParquet('a/b.PARQUET'), true);
  assert.equal(isParquet('a.parquet.txt'), false);
  assert.equal(rangePath('b', 'a b.parquet'), '/api/buckets/b/objects/range?key=a+b.parquet');
});
