// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// Modal dialogs: focus moves in on open, stays in while Tab cycles, and returns to the opener on close.

const FOCUSABLE = 'a[href], button:not([disabled]), input:not([disabled]):not([type="hidden"]), select:not([disabled]), textarea:not([disabled]), summary, [contenteditable="true"], [tabindex]:not([tabindex="-1"])';

export const focusable = root =>
  [...root.querySelectorAll(FOCUSABLE)].filter(element => element.getClientRects().length);

/** The explicit choice, else Cancel when the action destroys something, else the first field or control. */
export function initialFocus(dialog) {
  const visible = selector => [...dialog.querySelectorAll(selector)].find(element => element.getClientRects().length);
  const body = dialog.querySelector('.modal-body');
  return visible('[data-autofocus]')
    || (visible('.modal-footer .btn-danger') && visible('.modal-footer .btn-secondary'))
    || (body && focusable(body)[0])
    || focusable(dialog)[0];
}

/** Where Tab goes from {@code current} so that focus never leaves the dialog; null lets the browser move. */
export function wrapTarget(items, current, backwards) {
  if (!items.length) return null;
  const index = items.indexOf(current);
  if (index === -1) return items[backwards ? items.length - 1 : 0];
  if (backwards && index === 0) return items.at(-1);
  if (!backwards && index === items.length - 1) return items[0];
  return null;
}

export function createDialogs(doc = document) {
  const openers = new Map();
  const topmost = () => [...doc.querySelectorAll('.modal-backdrop:not(.hidden)')].at(-1);

  const open = id => {
    const dialog = doc.getElementById(id);
    if (!dialog) return;
    const wasOpen = !dialog.classList.contains('hidden');
    if (!wasOpen) openers.set(id, doc.activeElement);
    dialog.classList.remove('hidden');
    dialog.setAttribute('aria-hidden', 'false');
    const title = dialog.querySelector('.modal-title');
    if (title && !dialog.hasAttribute('aria-labelledby')) {
      title.id ||= `${id}Title`;
      dialog.setAttribute('aria-labelledby', title.id);
    }
    if (!wasOpen || !dialog.contains(doc.activeElement)) initialFocus(dialog)?.focus();
  };

  const close = id => {
    const dialog = doc.getElementById(id);
    if (!dialog) return;
    const wasOpen = !dialog.classList.contains('hidden');
    dialog.classList.add('hidden');
    dialog.setAttribute('aria-hidden', 'true');
    const opener = openers.get(id);
    openers.delete(id);
    if (wasOpen && opener?.isConnected) opener.focus();
    dialog.dispatchEvent(new CustomEvent('s3webui:dialogclosed', { bubbles: true }));
  };

  const keydown = event => {
    const dialog = topmost();
    if (!dialog || event.defaultPrevented) return;
    if (event.key === 'Escape') {
      // A static dialog closes only while it offers a close button of its own.
      const closable = dialog.dataset.static !== 'true' || dialog.querySelector('#s3SessionClose:not(.hidden)');
      if (closable) close(dialog.id);
    } else if (event.key === 'Tab') {
      const target = wrapTarget(focusable(dialog), doc.activeElement, event.shiftKey);
      if (target) {
        event.preventDefault();
        target.focus();
      }
    } else if (event.key === 'Enter' && !event.repeat && event.target.matches?.('input:not([type="search"]):not([type="checkbox"]):not([type="file"])')) {
      const primary = [...dialog.querySelectorAll('.modal-footer .btn-primary, .modal-footer .btn-danger')]
        .filter(button => button.getClientRects().length && !button.disabled);
      if (primary.length === 1) {
        event.preventDefault();
        primary[0].click();
      }
    }
  };

  /** A styled stand-in for window.confirm(); resolves to true only when the action button is used. */
  const confirmAction = ({ title, message, action, dismiss = 'Cancel' }) => new Promise(resolve => {
    doc.getElementById('confirmDialogTitle').textContent = title;
    doc.getElementById('confirmDialogMessage').textContent = message;
    const button = doc.getElementById('confirmDialogAction');
    button.textContent = action;
    doc.getElementById('confirmDialogDismiss').textContent = dismiss;
    const dialog = doc.getElementById('confirmDialog');
    let confirmed = false;
    button.onclick = () => { confirmed = true; close('confirmDialog'); };
    dialog.addEventListener('s3webui:dialogclosed', () => resolve(confirmed), { once: true });
    open('confirmDialog');
  });

  return { open, close, keydown, confirmAction };
}
