// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// One way to write dates everywhere: ISO order, in the browser's time zone.

const pad = value => String(value).padStart(2, '0');

const parse = value => {
  const date = new Date(value);
  return value === null || value === undefined || value === '' || Number.isNaN(date.getTime()) ? null : date;
};

export function formatDate(value) {
  const date = parse(value);
  return date ? `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}` : '-';
}

export function formatDateTime(value, { seconds = false } = {}) {
  const date = parse(value);
  if (!date) return '-';
  const time = `${pad(date.getHours())}:${pad(date.getMinutes())}${seconds ? `:${pad(date.getSeconds())}` : ''}`;
  return `${formatDate(date)} ${time}`;
}

/** The full time with its zone, for tooltips. */
export function describeDateTime(value) {
  const date = parse(value);
  if (!date) return '';
  const zone = new Intl.DateTimeFormat('en', { timeZoneName: 'short' }).formatToParts(date)
    .find(part => part.type === 'timeZoneName')?.value || '';
  return `${formatDateTime(date, { seconds: true })} ${zone}`.trim();
}

/** Rewrites server-rendered {@code <time data-local="date|datetime">} elements. */
export function localizeTimes(root = document) {
  root.querySelectorAll('time[data-local]').forEach(element => {
    const value = element.getAttribute('datetime');
    if (!parse(value)) return;
    element.textContent = element.dataset.local === 'date' ? formatDate(value) : formatDateTime(value);
    element.title = describeDateTime(value);
  });
}
