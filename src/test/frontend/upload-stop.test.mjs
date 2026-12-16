// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
import test from 'node:test';
import assert from 'node:assert/strict';
import { createTransfer } from '../../main/frontend/upload-transfer.mjs';
import { summarizeUpload } from '../../main/frontend/upload-result.mjs';

function setup({ onSend }) {
  const requests = [];
  const transfer = createTransfer({
    partSize: 4,
    appUrl: path => path,
    csrfToken: () => null,
    describe: () => 'failed',
    request: async (path, options) => {
      requests.push(`${options.method} ${path.split('?')[0]}`);
      return { ok: true, json: async () => ({ uploadId: 'u1' }) };
    },
    createXhr: () => {
      const xhr = { upload: {}, open() {}, setRequestHeader() {}, getResponseHeader: () => null };
      xhr.abort = () => xhr.onabort();
      xhr.send = () => onSend(xhr);
      return xhr;
    }
  });
  return { transfer, requests };
}
const big = { name: 'big.bin', size: 10, type: '', slice: () => ({ size: 4 }) };

test('stopping aborts the part in flight and removes the unfinished multipart upload', async () => {
  const stopper = new AbortController();
  const { transfer, requests } = setup({ onSend: () => queueMicrotask(() => stopper.abort()) });
  await assert.rejects(transfer({ bucket: 'b', prefix: '' }, big, { signal: stopper.signal, progress() {} }), { stopped: true });
  assert.deepEqual(requests, ['POST /api/buckets/b/multipart/initiate', 'DELETE /api/buckets/b/multipart/abort']);
});

test('nothing is sent for files still waiting when the batch is stopped', async () => {
  const stopper = new AbortController();
  stopper.abort();
  const { transfer, requests } = setup({ onSend: () => assert.fail('sent') });
  await assert.rejects(transfer({ bucket: 'b', prefix: '' }, big, { signal: stopper.signal, progress() {} }), { stopped: true });
  assert.deepEqual(requests, []);
});

test('a finished multipart upload is completed, not removed', async () => {
  const { transfer, requests } = setup({ onSend: xhr => queueMicrotask(() => { xhr.status = 200; xhr.responseText = '{"eTag":"e"}'; xhr.onload(); }) });
  await transfer({ bucket: 'b', prefix: 'x' }, big, { signal: new AbortController().signal, progress() {} });
  assert.deepEqual(requests, ['POST /api/buckets/b/multipart/initiate', 'POST /api/buckets/b/multipart/complete']);
});

test('a stopped batch says how much arrived', () => {
  const summary = summarizeUpload([{ name: 'a', size: 1 }, { name: 'b', size: 1, stopped: true, error: 'Not uploaded' }], 'media');
  assert.equal(summary.title, 'Upload stopped');
  assert.match(summary.text, /^1 of 2 files .* uploaded to media$/);
});
