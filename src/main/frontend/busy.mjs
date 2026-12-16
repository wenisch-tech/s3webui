// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// Marks the button that started a request until the server answers, and ignores clicks on it meanwhile.

export function createBusyTracker({ schedule = callback => setTimeout(callback, 0) } = {}) {
  const pending = new Map();
  let trigger = null;

  const setTrigger = control => {
    trigger = control;
    // Only requests made while the click is being handled belong to it.
    schedule(() => { if (trigger === control) trigger = null; });
  };

  const capture = event => {
    const control = event.target.closest?.('button, a.btn-primary, a.btn-secondary');
    if (!control) return;
    if (control.getAttribute('aria-busy') === 'true') {
      event.preventDefault();
      event.stopImmediatePropagation();
      return;
    }
    setTrigger(control);
  };

  const track = request => {
    const control = trigger;
    if (!control) return request;
    pending.set(control, (pending.get(control) || 0) + 1);
    control.setAttribute('aria-busy', 'true');
    return request.finally(() => {
      const left = pending.get(control) - 1;
      if (left) return pending.set(control, left);
      pending.delete(control);
      control.removeAttribute('aria-busy');
    });
  };

  return { capture, track, setTrigger };
}
