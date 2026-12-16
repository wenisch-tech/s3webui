// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// Re-reads the current page and swaps in its <main>, so a change shows without a full reload.

const signature = element => element && (element.id
  ? `#${element.id}`
  : `${element.tagName}|${element.getAttribute('aria-label') || element.textContent.trim()}`);

const findBySignature = (root, wanted) =>
  [...root.querySelectorAll('a, button, input, select')].find(element => signature(element) === wanted);

export function createPageRefresher({
  doc = document,
  fetchPage,
  parse = html => new DOMParser().parseFromString(html, 'text/html'),
  before = () => {},
  after = () => {}
}) {
  let latest = 0;
  return async () => {
    const request = ++latest;
    const next = parse(await fetchPage()).querySelector('main');
    if (!next) throw new Error('The page could not be read');
    // A newer refresh has been asked for meanwhile; this answer is already stale.
    if (request !== latest) return;
    const main = doc.querySelector('main');
    const focused = doc.activeElement;
    const focusKey = main.contains(focused) || focused === doc.body ? signature(focused) : null;
    const state = before();
    main.replaceWith(next);
    after(state);
    if (focusKey) {
      const target = findBySignature(next, focusKey);
      if (target) target.focus({ preventScroll: true });
      else {
        const title = next.querySelector('h1');
        title?.setAttribute('tabindex', '-1');
        title?.focus({ preventScroll: true });
      }
    }
  };
}
