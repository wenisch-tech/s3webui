// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { collectDropped, fromSelection } from '../../main/frontend/folder-files.mjs';
import { createTransfer } from '../../main/frontend/upload-transfer.mjs';

const fileEntry = fullPath => ({
  isDirectory: false, fullPath,
  file: resolve => resolve({ name: fullPath.split('/').pop(), size: 1 })
});
// Hands out its children one per call, as browsers hand out large folders in batches.
const folderEntry = (fullPath, children) => ({
  isDirectory: true, fullPath,
  createReader() {
    let next = 0;
    return { readEntries: resolve => resolve(children.slice(next, ++next)) };
  }
});
const dropped = entry => ({ kind: 'file', webkitGetAsEntry: () => entry, getAsFile: () => ({ name: 'loose.txt', size: 1 }) });
const paths = result => result.items.map(item => item.path);

const tree = folderEntry('/photos', [
  fileEntry('/photos/a.jpg'),
  fileEntry('/photos/.DS_Store'),
  folderEntry('/photos/2026', [fileEntry('/photos/2026/a.jpg'), folderEntry('/photos/2026/empty', [])])
]);

test('reads nested folders and loose files, leaving out system files', async () => {
  const result = await collectDropped({ items: [dropped(tree), dropped({ isDirectory: false })] });
  assert.deepEqual(paths(result), ['photos/a.jpg', 'photos/2026/a.jpg', 'loose.txt']);
  assert.equal(result.tooMany, false);
});

test('stops beyond the limit', async () => {
  const result = await collectDropped({ items: [dropped(tree)] }, { limit: 1 });
  assert.equal(result.tooMany, true);
});

test('names what could not be read', async () => {
  const broken = { isDirectory: false, fullPath: '/d/x', file: (resolve, reject) => reject(new Error('gone')) };
  const result = await collectDropped({ items: [dropped(folderEntry('/d', [broken, fileEntry('/d/y')]))] });
  assert.deepEqual(paths(result), ['d/y']);
  assert.deepEqual(result.unreadable, ['d/x']);
});

test('keeps the paths of a chosen folder', () => {
  const chosen = [{ name: 'a', webkitRelativePath: 'f/s/a' }, { name: 'Thumbs.db', webkitRelativePath: 'f/Thumbs.db' },
    { name: 'Thumbs.db', webkitRelativePath: '' }];
  assert.deepEqual(fromSelection(chosen).map(item => item.path), ['f/s/a', 'Thumbs.db']);
});

async function send(prefix, path, size) {
  const urls = [];
  const names = [];
  const transfer = createTransfer({
    appUrl: url => url,
    csrfToken: () => null,
    describe: () => 'failed',
    partSize: 10,
    request: async url => { urls.push(url); return { ok: true, json: async () => ({ uploadId: 'u' }) }; },
    createXhr: () => ({
      upload: {}, status: 200, responseText: '{"eTag":"e"}',
      open: (method, url) => urls.push(url),
      setRequestHeader() {},
      send(body) {
        if (body instanceof FormData) names.push(body.get('file').name);
        this.onload();
      }
    })
  });
  const file = new File(['x'.repeat(size)], path.split('/').pop());
  await transfer({ bucket: 'b', prefix }, file, { signal: new AbortController().signal, progress() {}, path });
  return { url: decodeURIComponent(urls[0]), name: names[0] };
}

test('a small file sends its folders in the prefix', async () => {
  assert.deepEqual(await send('in', 'ph otos/ü/a.jpg', 1),
    { url: '/api/buckets/b/objects/upload?prefix=in/ph otos/ü/', name: 'a.jpg' });
  assert.equal((await send('', 'f/a', 1)).url, '/api/buckets/b/objects/upload?prefix=f/');
});

test('a large file has the whole path in its key', async () => {
  assert.match((await send('in/', 'f/s/big.bin', 25)).url, /multipart\/initiate\?key=in\/f\/s\/big\.bin&/);
});
