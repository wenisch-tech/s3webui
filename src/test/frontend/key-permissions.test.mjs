// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
import assert from 'node:assert/strict';
import test from 'node:test';
import { isDenied } from '../../main/frontend/key-permissions.mjs';

test('an element is disabled when any of its needs is denied', () => {
  assert.equal(isDenied('write delete', 'delete read'), true);
  assert.equal(isDenied('write', 'cors-write delete'), false);
  assert.equal(isDenied('write', undefined), false);
  assert.equal(isDenied(undefined, 'write'), false);
});
