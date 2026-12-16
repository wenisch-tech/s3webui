// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { nextIndex, parentPath } from '../../main/frontend/keyboard-nav.mjs';

const list = [0, 1, 2].map(row => ({ top: row * 40, left: 0 }));
// Two full lines of three cards and one card on the third.
const grid = [0, 1, 2, 3, 4, 5, 6].map(i => ({ top: Math.floor(i / 3) * 200, left: (i % 3) * 300 }));

test('a list moves up and down and stops at its ends', () => {
  assert.equal(nextIndex(list, 0, 'ArrowDown'), 1);
  assert.equal(nextIndex(list, 1, 'ArrowUp'), 0);
  assert.equal(nextIndex(list, 0, 'ArrowUp'), 0);
  assert.equal(nextIndex(list, 2, 'ArrowDown'), 2);
  assert.equal(nextIndex(list, 1, 'ArrowRight'), 1);
  assert.equal(nextIndex(list, 1, 'Home'), 0);
  assert.equal(nextIndex(list, 0, 'End'), 2);
});

test('a grid moves by column and by card', () => {
  assert.equal(nextIndex(grid, 1, 'ArrowDown'), 4);
  assert.equal(nextIndex(grid, 4, 'ArrowUp'), 1);
  assert.equal(nextIndex(grid, 5, 'ArrowDown'), 6);
  assert.equal(nextIndex(grid, 2, 'ArrowRight'), 3);
  assert.equal(nextIndex(grid, 3, 'ArrowLeft'), 2);
});

test('going up leads to the parent folder, then to the overview', () => {
  assert.equal(parentPath('b', 'a/c d/'), '/buckets/b?prefix=a%2F');
  assert.equal(parentPath('b', 'a/'), '/buckets/b');
  assert.equal(parentPath('b', ''), '/');
  assert.equal(parentPath(undefined), null);
});
