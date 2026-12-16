// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// Turns what was dropped or chosen into { file, path } items, where path is relative to the upload
// destination and keeps the folders the file was in.

export const MAX_UPLOAD_FILES = 10000;
// Written into folders by the operating system, never wanted in a bucket.
const SKIPPED = new Set(['.DS_Store', 'Thumbs.db']);

const inFolderAndSkipped = (path, name) => path.includes('/') && SKIPPED.has(name);

/** What a file input gave: a folder picker names the path, a file picker only the file. */
export const fromSelection = files => Array.from(files)
  .map(file => ({ file, path: file.webkitRelativePath || file.name }))
  .filter(({ file, path }) => !inFolderAndSkipped(path, file.name));

/**
 * Reads a drop, folders included. The entries are taken before the first await, because the browser
 * empties the DataTransfer once the drop event returns. {@code tooMany} is set when the walk stopped
 * beyond {@code limit} files.
 */
export async function collectDropped(transfer, { limit = MAX_UPLOAD_FILES } = {}) {
  const result = { items: [], unreadable: [], tooMany: false };
  const dropped = Array.from(transfer.items || []).filter(item => item.kind === 'file');
  const roots = dropped.length
    ? dropped.map(item => {
      const entry = item.webkitGetAsEntry?.();
      return entry?.isDirectory ? { entry } : { file: item.getAsFile() };
    })
    : Array.from(transfer.files || [], file => ({ file }));

  const add = (file, path) => {
    if (result.items.length >= limit) result.tooMany = true;
    else result.items.push({ file, path });
  };

  const walk = async entry => {
    if (result.tooMany) return;
    const path = entry.fullPath.replace(/^\//, '');
    try {
      if (!entry.isDirectory) {
        const file = await new Promise((resolve, reject) => entry.file(resolve, reject));
        if (!inFolderAndSkipped(path, file.name)) add(file, path);
        return;
      }
      const reader = entry.createReader();
      // A folder is handed out in batches; an empty one marks the end.
      for (;;) {
        const batch = await new Promise((resolve, reject) => reader.readEntries(resolve, reject));
        if (!batch.length || result.tooMany) return;
        for (const child of batch) await walk(child);
      }
    } catch {
      result.unreadable.push(path);
    }
  };

  for (const root of roots) {
    if (root.entry) await walk(root.entry);
    else if (root.file) add(root.file, root.file.name);
  }
  return result;
}
