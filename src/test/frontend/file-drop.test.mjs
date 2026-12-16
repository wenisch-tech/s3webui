// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
import assert from 'node:assert/strict';
import test from 'node:test';
import { createFileDrop, destinationLabel, resolveTarget } from '../../main/frontend/file-drop.mjs';

const classes = () => {
  const set = new Set();
  return { set, add: name => set.add(name), remove: name => set.delete(name) };
};

// An element that answers closest() for exactly one selector, or none.
const element = (selector = null, dataset = {}) => {
  const node = { dataset, classList: classes() };
  node.closest = wanted => (wanted === selector ? node : null);
  return node;
};
const bucketCard = name => element('[data-drop-bucket]', { dropBucket: name });
const folderRow = key => element('tr[data-object-directory="true"]', { objectKey: key });

function setup({ page = { bucket: 'photos', prefix: 'a/' }, mode = 'page' } = {}) {
  const listeners = {}, drops = [], notices = [];
  const body = { classList: classes() }, hint = {}, zone = { classList: classes() };
  const control = { mode };
  createFileDrop({
    doc: {
      body,
      getElementById: id => (id === 'fileDropHint' ? hint : zone),
      querySelector: () => ({}),
      querySelectorAll: () => [{ getClientRects: () => [1] }]
    },
    win: {
      addEventListener: (type, listener) => { listeners[type] = listener; },
      setTimeout: () => 1,
      clearTimeout() {}
    },
    page: () => page,
    state: () => control.mode,
    onDrop: (target, files) => drops.push({ target, files }),
    notify: message => notices.push(message)
  });
  const fire = (type, target = element(), { types = ['Files'], items, files = [{ name: 'f' }] } = {}) => {
    const event = {
      target, relatedTarget: null, prevented: false,
      preventDefault() { this.prevented = true; },
      dataTransfer: { types, items, files }
    };
    listeners[type](event);
    return event;
  };
  return { fire, drops, notices, body, hint, zone, control };
}

test('a drop goes to the bucket or folder under the pointer, else the current folder', () => {
  const dashboard = { bucket: undefined };
  const bucketPage = { bucket: 'photos', prefix: 'a/' };
  assert.equal(resolveTarget(bucketCard('logs'), dashboard).bucket, 'logs');
  assert.equal(resolveTarget(element(), dashboard), null);
  assert.equal(resolveTarget(folderRow('a/b/'), bucketPage).prefix, 'a/b/');
  assert.equal(resolveTarget(element(), bucketPage).prefix, 'a/');
  assert.equal(destinationLabel({ bucket: 'photos', prefix: '' }), 'photos/');
  assert.equal(destinationLabel({ bucket: 'photos', prefix: 'a/b' }), 'photos/a/b/');
});

test('dragging highlights the target and dropping hands over the files', async () => {
  const ui = setup();
  const row = folderRow('a/b/');
  const over = ui.fire('dragover', row);
  assert.ok(over.prevented);
  assert.equal(over.dataTransfer.dropEffect, 'copy');
  assert.ok(ui.body.classList.set.has('is-dragging-files'));
  assert.ok(row.classList.set.has('drop-target'));
  assert.equal(ui.hint.textContent, 'Upload to photos/a/b/');

  ui.fire('drop', row);

  await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(ui.drops, [{ target: { bucket: 'photos', prefix: 'a/b/' }, files: [{ file: { name: 'f' }, path: 'f' }] }]);
  assert.ok(!ui.body.classList.set.has('is-dragging-files'));
  assert.ok(!row.classList.set.has('drop-target'));
});

test('leaving the window removes the indication', () => {
  const ui = setup();
  const row = folderRow('a/b/');
  ui.fire('dragenter', row);
  ui.fire('dragleave', row);
  assert.ok(!ui.body.classList.set.has('is-dragging-files'));
  assert.ok(!row.classList.set.has('drop-target'));
});

test('beside the buckets on the dashboard nothing is accepted', async () => {
  const ui = setup({ page: {} });
  const over = ui.fire('dragover');
  assert.ok(over.prevented);
  assert.equal(over.dataTransfer.dropEffect, 'none');
  assert.equal(ui.hint.textContent, 'Drop onto a bucket');
  assert.ok(ui.fire('drop').prevented);
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(ui.drops.length, 0);
});

test('text drags and drags that began on the page are ignored', async () => {
  const ui = setup();
  assert.ok(!ui.fire('dragover', element(), { types: ['text/plain'] }).prevented);
  ui.fire('dragstart');
  assert.ok(!ui.fire('dragover').prevented);
  ui.fire('drop');
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(ui.drops.length, 0);
  ui.fire('dragend');
  assert.ok(ui.fire('dragover').prevented);
});

test('the upload dialog takes more files; other dialogs and running uploads refuse them', async () => {
  const ui = setup({ mode: 'dialog' });
  ui.fire('dragover');
  assert.ok(ui.zone.classList.set.has('dragover'));
  assert.ok(!ui.body.classList.set.has('is-dragging-files'));
  ui.fire('drop');
  await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(ui.drops, [{ target: null, files: [{ file: { name: 'f' }, path: 'f' }] }]);

  for (const mode of ['blocked', 'uploading']) {
    ui.control.mode = mode;
    assert.ok(ui.fire('drop').prevented);
    await new Promise(resolve => setImmediate(resolve));
  }
  assert.equal(ui.drops.length, 1);
  assert.equal(ui.notices.length, 2);
});

