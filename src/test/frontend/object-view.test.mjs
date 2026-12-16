// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
import assert from 'node:assert/strict';
import test from 'node:test';
import { createObjectViewController, normalizeObjectView } from '../../main/frontend/object-view.mjs';

function page() {
  const classes = () => {
    const set = new Set();
    return { set, toggle: (name, on) => (on ? set.add(name) : set.delete(name)) };
  };
  const table = { classList: classes() };
  const buttons = ['list', 'cards'].map(view =>
    ({ dataset: { objectView: view }, classList: classes(), setAttribute(name, value) { this[name] = value; } }));
  const body = { closest: () => table };
  const root = { getElementById: id => (id === 'objectTableBody' ? body : null), querySelectorAll: () => buttons };
  return { table, buttons, root };
}

test('anything but cards is the list view', () => {
  assert.equal(normalizeObjectView('cards'), 'cards');
  for (const view of ['list', null, undefined, 'grid']) assert.equal(normalizeObjectView(view), 'list');
});

test('the chosen view is applied and remembered', () => {
  const values = new Map();
  const storage = () => ({ getItem: key => values.get(key) ?? null, setItem: (key, value) => values.set(key, value) });
  const first = page();
  createObjectViewController({ root: first.root, storage }).set('cards');
  assert.ok(first.table.classList.set.has('card-view'));
  assert.deepEqual(first.buttons.map(button => button['aria-pressed']), ['false', 'true']);

  const next = page();
  createObjectViewController({ root: next.root, storage }).restore();
  assert.ok(next.table.classList.set.has('card-view'));
});

test('pages without a file listing keep their tables as lists', () => {
  const other = { classList: { toggle: () => assert.fail('another table was changed') } };
  const root = { getElementById: () => null, querySelector: () => other, querySelectorAll: () => [] };
  createObjectViewController({ root, storage: () => ({ getItem: () => 'cards' }) }).restore();
});

test('blocked storage still switches the view', () => {
  const current = page();
  const view = createObjectViewController({ root: current.root, storage: () => { throw new Error('blocked'); } });
  view.restore();
  view.set('cards');
  assert.ok(current.table.classList.set.has('card-view'));
});
