// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { runParallel } from '../../main/frontend/parallel.mjs';

test('runs every item once with no more than the limit at a time', async () => {
  let running = 0;
  let most = 0;
  const done = [];
  await runParallel([5, 1, 4, 1, 3, 2, 1, 2, 1], 4, async (milliseconds, index) => {
    most = Math.max(most, ++running);
    await new Promise(resolve => setTimeout(resolve, milliseconds));
    running--;
    done.push(index);
  });
  assert.equal(most, 4);
  assert.deepEqual(done.sort((a, b) => a - b), [0, 1, 2, 3, 4, 5, 6, 7, 8]);
});

test('finishes at once without items', async () => {
  await runParallel([], 4, () => assert.fail('nothing to run'));
});
