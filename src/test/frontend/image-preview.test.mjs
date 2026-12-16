// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
import assert from 'node:assert/strict';
import test from 'node:test';
import {
  enhanceImageRow, hoverPosition, isPreviewableImage, previewPath, showsThumbnail
} from '../../main/frontend/image-preview.mjs';

// Just enough of a DOM element for enhanceImageRow.
function element(tag) {
  return {
    tag, children: [], listeners: {}, parent: null,
    setAttribute() {},
    addEventListener(type, listener) { this.listeners[type] = listener; },
    append(...nodes) { nodes.forEach(node => { node.parent = this; this.children.push(node); }); },
    prepend(node) { node.parent = this; this.children.unshift(node); },
    replaceWith(node) {
      node.parent = this.parent;
      this.parent.children[this.parent.children.indexOf(this)] = node;
    },
    querySelector() { return this.children[0]; },
    get firstElementChild() { return this.children[0]; },
    get lastElementChild() { return this.children.at(-1); }
  };
}

function enhance(dataset, thumbnails = { enabled: true, maxBytes: 1000 }) {
  const cells = Array.from({ length: 5 }, () => element('td'));
  const content = element('div');
  const icon = element('i');
  const label = element('span');
  content.append(icon, label);
  cells[1].append(content);
  const actions = element('div');
  cells[4].append(actions);
  const hovered = [];
  const opened = [];
  enhanceImageRow({ dataset, cells }, {
    bucket: 'photos',
    thumbnails,
    openPreview: key => opened.push(key),
    hover: { attach: (target, picture, options) => hovered.push({ target, picture, ...options }), hide() {} },
    doc: { createElement: element }
  });
  return { content, icon, label, actions, hovered, opened };
}

const file = (key, size = 500) =>
  ({ objectKey: key, objectName: key, objectSize: String(size), objectDirectory: 'false' });

test('raster image extensions are previewable, SVG and other files are not', () => {
  for (const name of ['a.png', 'a.JPG', 'a.jpeg', 'a.gif', 'a.webp', 'a.bmp', 'a.avif']) {
    assert.ok(isPreviewableImage(name), name);
  }
  for (const name of ['a.svg', 'a.txt', 'a.png.html', 'png', '']) assert.ok(!isPreviewableImage(name), name);
});

test('thumbnails need the setting and a size within the cap', () => {
  const rules = { enabled: true, maxBytes: 100 };
  assert.ok(showsThumbnail(100, rules));
  assert.ok(!showsThumbnail(101, rules));
  assert.ok(!showsThumbnail(0, rules));
  assert.ok(!showsThumbnail(50, { enabled: false, maxBytes: 100 }));
  assert.ok(!showsThumbnail(50, undefined));
});

test('object keys are encoded into the preview URL', () => {
  assert.equal(previewPath('photos', 'a b/c&d.png'), '/api/buckets/photos/objects/preview?key=a+b%2Fc%26d.png');
});

test('a small image gets a thumbnail, a preview button and hover on thumbnail and name', () => {
  const row = enhance(file('dir/cat.png'));
  const [thumbnail] = row.content.children;
  assert.equal(thumbnail.className, 'image-thumb');
  assert.equal(thumbnail.children[0].src, '/api/buckets/photos/objects/preview?key=dir%2Fcat.png');
  assert.equal(thumbnail.children[0].loading, 'lazy');
  assert.equal(row.actions.children.length, 1);
  assert.deepEqual(row.hovered.map(entry => entry.target), [thumbnail, row.label]);
  // Both open the card beside the file name, so it never covers the row.
  assert.deepEqual(row.hovered.map(entry => entry.anchor), [row.label, row.label]);
  assert.equal(row.hovered[0].picture.name, 'cat.png');
  row.actions.children[0].listeners.click();
  thumbnail.listeners.click();
  row.label.listeners.click();
  assert.deepEqual(row.opened, ['dir/cat.png', 'dir/cat.png', 'dir/cat.png']);
});

test('a large image or a disabled setting keeps the icon but can still be previewed', () => {
  for (const row of [enhance(file('big.png', 2000)), enhance(file('cat.png'), { enabled: false, maxBytes: 1000 })]) {
    assert.equal(row.content.children[0], row.icon);
    assert.equal(row.actions.children.length, 1);
    assert.equal(row.hovered.length, 0);
    row.label.listeners.click();
    assert.equal(row.opened.length, 1);
  }
});

test('folders and other files are left alone', () => {
  for (const row of [enhance(file('notes.txt')), enhance({ ...file('album.png/'), objectDirectory: 'true' })]) {
    assert.equal(row.content.children[0], row.icon);
    assert.equal(row.actions.children.length, 0);
    assert.equal(row.label.listeners.click, undefined);
    assert.equal(row.hovered.length, 0);
  }
});

test('a thumbnail that fails to load restores the icon and stops hovering', () => {
  const row = enhance(file('fake.png'));
  row.content.children[0].children[0].listeners.error();
  assert.equal(row.content.children[0], row.icon);
  assert.equal(row.hovered[1].enabled(), false);
});

test('the hover preview flips left and stays inside the viewport', () => {
  const size = { width: 300, height: 300 };
  const viewport = { width: 1000, height: 600 };
  assert.deepEqual(hoverPosition({ left: 50, right: 90, top: 280, height: 40 }, size, viewport), { left: 106, top: 150 });
  assert.deepEqual(hoverPosition({ left: 800, right: 900, top: 580, height: 20 }, size, viewport), { left: 484, top: 284 });
  assert.equal(hoverPosition({ left: 50, right: 90, top: 0, height: 40 }, size, viewport).top, 16);
});
