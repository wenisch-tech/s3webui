// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
import assert from 'node:assert/strict';
import test from 'node:test';
import { formatDate, formatDateTime } from '../../main/frontend/dates.mjs';
import { wrapTarget } from '../../main/frontend/dialogs.mjs';

test('dates are written in ISO order in local time', () => {
  const local = new Date(2026, 11, 2, 21, 4, 9);
  assert.equal(formatDate(local.toISOString()), '2026-12-02');
  assert.equal(formatDateTime(local.toISOString()), '2026-12-02 21:04');
  assert.equal(formatDateTime(local, { seconds: true }), '2026-12-02 21:04:09');
  for (const value of [null, undefined, '', 'nonsense']) assert.equal(formatDateTime(value), '-');
});

test('Tab wraps at both ends of a dialog and pulls stray focus back in', () => {
  const items = ['first', 'middle', 'last'];
  assert.equal(wrapTarget(items, 'last', false), 'first');
  assert.equal(wrapTarget(items, 'first', true), 'last');
  assert.equal(wrapTarget(items, 'middle', false), null);
  assert.equal(wrapTarget(items, 'outside', false), 'first');
  assert.equal(wrapTarget(items, 'outside', true), 'last');
  assert.equal(wrapTarget([], 'outside', false), null);
});
