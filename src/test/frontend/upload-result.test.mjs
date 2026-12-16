// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
import assert from 'node:assert/strict';
import test from 'node:test';
import { summarizeUpload } from '../../main/frontend/upload-result.mjs';

const ok = (name, size = 10) => ({ name, size });
const bad = name => ({ name, size: 10, error: 'HTTP 403' });

test('a clean batch reports count, size and destination', () => {
  const summary = summarizeUpload([ok('a', 1024), ok('b', 1024)], 'photos/2026/');
  assert.equal(summary.tone, 'success');
  assert.equal(summary.text, '2 files (2.0 KB) uploaded to photos/2026/');
});

test('failures are counted and listed first with their reason', () => {
  const summary = summarizeUpload([ok('a'), bad('b')], 'photos/');
  assert.equal(summary.tone, 'partial');
  assert.equal(summary.title, '1 file failed');
  assert.equal(summary.text, '1 of 2 files (10 B) uploaded to photos/');
  assert.deepEqual(summary.items.map(item => [item.name, item.failed, item.detail]), [['b', true, 'HTTP 403'], ['a', false, '10 B']]);
});

test('a batch where nothing arrived says so', () => {
  const summary = summarizeUpload([bad('a'), bad('b')], 'photos/');
  assert.equal(summary.tone, 'failed');
  assert.equal(summary.text, 'Nothing was uploaded to photos/');
});
