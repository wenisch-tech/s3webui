// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// Arrow-key navigation through the bucket overview and the object listing. It moves real focus, so
// screen readers follow, and leaves Enter on links (buckets, folders) to the browser. Backspace is the
// way back out.

const KEYS = new Set(['ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight', 'Home', 'End']);
// Where keys already mean something else: typing, choosing a value, an open menu.
const BUSY = 'input:not([type="checkbox"]), select, textarea, [contenteditable="true"], [role="menu"], [role="listbox"], [role="tablist"]';

/**
 * Where a key leads from item {@code current}, given each item's position. Items that share a line
 * form a grid: left and right step through it, up and down go to the nearest item of the next line.
 */
export function nextIndex(boxes, current, key) {
  if (key === 'Home') return 0;
  if (key === 'End') return boxes.length - 1;
  const here = boxes[current];
  const sameLine = box => Math.abs(box.top - here.top) < 2;
  if (key === 'ArrowLeft' || key === 'ArrowRight') {
    if (boxes.filter(sameLine).length < 2) return current;
    return Math.max(0, Math.min(boxes.length - 1, current + (key === 'ArrowRight' ? 1 : -1)));
  }
  const down = key === 'ArrowDown';
  let best = current;
  let bestScore = null;
  boxes.forEach((box, index) => {
    if (sameLine(box) || (box.top > here.top) !== down) return;
    const score = [Math.abs(box.top - here.top), Math.abs(box.left - here.left)];
    if (!bestScore || score[0] < bestScore[0] - 1
        || (Math.abs(score[0] - bestScore[0]) <= 1 && score[1] < bestScore[1])) {
      best = index;
      bestScore = score;
    }
  });
  return best;
}

/** The page one level up: the parent folder, or the overview from a bucket's root. */
export function parentPath(bucket, prefix = '') {
  if (!bucket) return null;
  if (!prefix) return '/';
  const parent = prefix.replace(/[^/]*\/?$/, '');
  return `/buckets/${encodeURIComponent(bucket)}${parent ? `?${new URLSearchParams({ prefix: parent })}` : ''}`;
}

const ITEMS = '#bucketCardsView .bucket-card, #bucketTableBody tr, #objectTableBody tr';

/** The element of a bucket or object that takes the focus: its link, or else its name. */
const target = item => item.querySelector('a.bucket-name')
  ?? item.querySelector('td a:not(.btn-icon)')
  ?? item.cells?.[1]?.firstElementChild?.lastElementChild;

export function createKeyboardNav({ doc = document, goUp = () => {} } = {}) {
  // Rows filtered out, on another page or in the hidden view have no box.
  const items = () => [...doc.querySelectorAll(ITEMS)].filter(item => item.getClientRects().length);

  const focus = item => {
    const element = item && target(item);
    if (!element) return;
    if (!element.matches('a[href], button')) element.setAttribute('tabindex', '-1');
    element.focus();
  };

  return function keydown(event) {
    if (event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey || event.shiftKey) return;
    if (doc.querySelector('.modal-backdrop:not(.hidden)')) return;
    const active = event.target;

    // From the filter field, arrow down steps into what it found.
    if (active.id === 'objectSearch') {
      if (event.key !== 'ArrowDown') return;
      event.preventDefault();
      focus(items()[0]);
      return;
    }
    if (active.matches(BUSY) || active.closest('[role="menu"]')) return;

    // Before looking for items: an empty folder must be left the same way. Held down, it goes one level.
    if (event.key === 'Backspace') {
      if (!event.repeat && goUp()) event.preventDefault();
      return;
    }

    const list = items();
    if (!list.length) return;
    const current = list.findIndex(item => item.contains(active));

    if (event.key === 'Enter') {
      // Links and buttons act on Enter by themselves; a file name opens its preview, if it has one.
      if (current >= 0 && !event.repeat && active === target(list[current]) && !active.matches('a[href], button')) {
        event.preventDefault();
        active.click();
      }
      return;
    }
    if (!KEYS.has(event.key)) return;
    if (current < 0) {
      // Only an arrow down or up with nothing focused enters the list.
      if (active !== doc.body || !event.key.startsWith('Arrow') || !/Up|Down/.test(event.key)) return;
      event.preventDefault();
      focus(list[0]);
      return;
    }
    event.preventDefault();
    focus(list[nextIndex(list.map(item => item.getBoundingClientRect()), current, event.key)]);
  };
}
