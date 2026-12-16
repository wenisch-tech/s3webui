// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { decodeText, detectDelimiter, parseDelimited, prettyJson, previewKind, readText, TEXT_LIMIT }
  from '../../main/frontend/text-preview.mjs';

test('recognises previewable names', () => {
  assert.equal(previewKind('a/b.PDF'), 'pdf');
  assert.equal(previewKind('app.log'), 'text');
  assert.equal(previewKind('values.yml'), 'text');
  assert.equal(previewKind('.env'), 'text');
  assert.equal(previewKind('a.zip'), null);
  assert.equal(previewKind('txt'), null);
});

test('drops a character cut off at the limit and recognises binary content', () => {
  const bytes = new TextEncoder().encode('aä').slice(0, 2);
  assert.equal(decodeText(bytes, true), 'a');
  assert.equal(decodeText(bytes, false), 'a�');
  assert.equal(decodeText(new Uint8Array([65, 0, 66]), false), null);
});

test('asks only for the first part and tells whether there is more', async () => {
  let asked;
  const fetchFn = async (url, { headers }) => {
    asked = headers.Range;
    return new Response('abc', { status: 206, headers: { 'Content-Range': 'bytes 0-2/10' } });
  };
  assert.deepEqual(await readText('/r', 10, { fetchFn }), { text: 'abc', truncated: true });
  assert.equal(asked, `bytes=0-${TEXT_LIMIT - 1}`);
});

test('reads nothing for an empty file and reports failures', async () => {
  const never = async () => assert.fail('no request expected');
  assert.deepEqual(await readText('/r', 0, { fetchFn: never }), { text: '', truncated: false });
  const emptied = async () => new Response(null, { status: 416 });
  assert.deepEqual(await readText('/r', 5, { fetchFn: emptied }), { text: '', truncated: false });
  await assert.rejects(readText('/r', 5, { fetchFn: async () => new Response(null, { status: 500 }) }), /500/);
});

test('indents valid JSON and leaves other text alone', () => {
  assert.equal(prettyJson('{"a":1}'), '{\n  "a": 1\n}');
  assert.equal(prettyJson('{"a":'), '{"a":');
});

test('parses quoted fields, line breaks and a row limit', () => {
  assert.deepEqual(parseDelimited('a,b\r\n"x, y","say ""hi""\nthere"\n,\n', ','),
    [['a', 'b'], ['x, y', 'say "hi"\nthere'], ['', '']]);
  assert.deepEqual(parseDelimited('a\tb', '\t'), [['a', 'b']]);
  assert.deepEqual(parseDelimited('1\n2\n3', ',', 2), [['1'], ['2']]);
});

test('detects the separator of a CSV file', () => {
  assert.equal(detectDelimiter('a,b,c\n1,2,3'), ',');
  assert.equal(detectDelimiter('Name;Preis\nApfel;1,50\nBirne;2,00'), ';');
  assert.equal(detectDelimiter('Menge, Stück;Preis, EUR\n1;1,50\n2;2,00'), ';');
  assert.equal(detectDelimiter('a\tb\n1\t2'), '\t');
  assert.equal(detectDelimiter('a|b\n1|2'), '|');
  assert.equal(detectDelimiter('a,b\n"x;y;z",2'), ',');
  assert.equal(detectDelimiter('single\nvalue'), ',');
});
