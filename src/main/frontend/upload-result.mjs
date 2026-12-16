// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// What the upload dialog says once a batch has ended.
import { formatObjectSize } from './bucket-search.mjs';

const files = count => `${count} file${count === 1 ? '' : 's'}`;

/** {@code results} holds one {name, size, error?, stopped?} per file of the batch. */
export function summarizeUpload(results, destination) {
  const done = results.filter(result => !result.error);
  const failed = results.length - done.length;
  const uploaded = `${formatObjectSize(done.reduce((sum, result) => sum + result.size, 0))}`;
  // Failures first, so they are not scrolled out of sight.
  const items = [...results.filter(result => result.error), ...done].map(result => ({
    name: result.name,
    failed: Boolean(result.error),
    detail: result.error || formatObjectSize(result.size)
  }));
  if (results.some(result => result.stopped)) {
    const broken = results.filter(result => result.error && !result.stopped).length;
    return { tone: 'partial', icon: 'exclamation-triangle', title: 'Upload stopped', items,
      text: (done.length ? `${done.length} of ${results.length} files (${uploaded}) uploaded to ${destination}`
        : `Nothing was uploaded to ${destination}`) + (broken ? `, ${broken} failed` : '') };
  }
  if (!failed) {
    return { tone: 'success', icon: 'check', title: 'All done!', items,
      text: `${files(done.length)} (${uploaded}) uploaded to ${destination}` };
  }
  if (done.length) {
    return { tone: 'partial', icon: 'exclamation-triangle', title: `${files(failed)} failed`, items,
      text: `${done.length} of ${results.length} files (${uploaded}) uploaded to ${destination}` };
  }
  return { tone: 'failed', icon: 'x-mark', title: 'Upload failed', items,
    text: `Nothing was uploaded to ${destination}` };
}
