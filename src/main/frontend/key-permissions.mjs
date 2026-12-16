// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only

/*
 * Disables what the session's S3 key may not do. An element names what it needs in data-needs; its scope
 * (the page, or one bucket's menu) lists what is denied in data-denied. aria-disabled is used, not
 * disabled, so the reason stays available as a tooltip and other code can keep toggling its buttons.
 */

export const REASON = 'The current S3 key is not allowed to do this';

export const isDenied = (needs, denied) => {
  const list = new Set((denied || '').split(' ').filter(Boolean));
  return (needs || '').split(' ').some(need => list.has(need));
};

const blocked = element => isDenied(element.dataset.needs, element.closest('[data-denied]')?.dataset.denied);

export function applyPermissions(root = document) {
  root.querySelectorAll('[data-needs]').forEach(element => {
    const denied = blocked(element);
    if (denied === (element.getAttribute('aria-disabled') === 'true')) return;
    if (denied) {
      element.dataset.title = element.getAttribute('title') || '';
      element.setAttribute('aria-disabled', 'true');
      element.setAttribute('title', REASON);
      return;
    }
    element.removeAttribute('aria-disabled');
    if (element.dataset.title) element.setAttribute('title', element.dataset.title);
    else element.removeAttribute('title');
  });
}

export function initKeyPermissions({ fetchJson, notify }) {
  const show = (scope, denied) => {
    scope.dataset.denied = denied.join(' ');
    applyPermissions(scope);
  };
  const load = async (scope, url) => {
    try {
      show(scope, await fetchJson(url));
    } catch {
      // Not knowing disables nothing; storage still enforces its permissions.
    }
  };
  const bucketUrl = (bucket, prefix = '') =>
    `/api/buckets/${encodeURIComponent(bucket)}/permissions?${new URLSearchParams({ prefix })}`;

  const refresh = () => {
    if (window.BUCKET) load(document.body, bucketUrl(window.BUCKET, window.PREFIX || ''));
    else if (document.querySelector('[data-needs="create-bucket"]')) load(document.body, '/api/permissions');
  };

  document.addEventListener('click', event => {
    // A bucket's menu on the overview is only checked once someone opens it.
    const menu = event.target.closest('.bucket-actions')?.closest('[data-perm-bucket]');
    if (menu) load(menu, bucketUrl(menu.dataset.permBucket));
    const element = event.target.closest('[data-needs]');
    if (!element || !blocked(element)) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    notify(REASON, 'danger');
  }, true);

  // Rows and dialogs are also built by scripts.
  new MutationObserver(() => applyPermissions()).observe(document.body, { childList: true, subtree: true });
  document.addEventListener('s3webui:refreshed', refresh);
  document.addEventListener('s3webui:refused', refresh);
  refresh();

  return { denies: need => isDenied(need, document.body.dataset.denied) };
}
