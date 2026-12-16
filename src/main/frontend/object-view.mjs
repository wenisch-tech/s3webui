// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// List or card layout of the object listing. Cards are the same table rows restyled with CSS, so
// sorting, filtering, paging, selection and row actions behave identically in both.

const STORAGE_KEY = 's3webui-object-view';

export const normalizeObjectView = view => (view === 'cards' ? 'cards' : 'list');

export function createObjectViewController({ root = document, storage = () => globalThis.localStorage } = {}) {
  const apply = view => {
    // Only the file listing: other pages have tables too, and they always stay lists.
    root.getElementById('objectTableBody')?.closest('table')?.classList.toggle('card-view', view === 'cards');
    root.querySelectorAll('[data-object-view]').forEach(button => {
      const active = button.dataset.objectView === view;
      button.classList.toggle('active', active);
      button.setAttribute('aria-pressed', String(active));
    });
  };

  const set = requested => {
    const view = normalizeObjectView(requested);
    apply(view);
    // Storage can be blocked; the choice then lasts until the page is left.
    try { storage().setItem(STORAGE_KEY, view); } catch {}
  };

  const restore = () => {
    let stored = null;
    try { stored = storage().getItem(STORAGE_KEY); } catch {}
    apply(normalizeObjectView(stored));
  };

  return { set, restore };
}
