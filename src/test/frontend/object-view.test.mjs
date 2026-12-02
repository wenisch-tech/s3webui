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
  return { table, buttons, root: { querySelector: () => table, querySelectorAll: () => buttons } };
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

test('blocked storage still switches the view', () => {
  const current = page();
  const view = createObjectViewController({ root: current.root, storage: () => { throw new Error('blocked'); } });
  view.restore();
  view.set('cards');
  assert.ok(current.table.classList.set.has('card-view'));
});
