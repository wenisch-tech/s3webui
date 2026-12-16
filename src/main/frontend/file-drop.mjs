// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// Dragging files over the window: shows where they can be dropped and hands them to the upload dialog.
// Targets are bucket cards and rows on the dashboard, and folder rows inside a bucket. Browsers only
// report a drag once it has entered the window.

import { collectDropped, MAX_UPLOAD_FILES } from './folder-files.mjs';

const FOLDER_ROW = 'tr[data-object-directory="true"]';
const TARGETS = `[data-drop-bucket], ${FOLDER_ROW}`;
// dragover repeats while the pointer is over the window, so silence means the drag is gone.
const STALE_MS = 1000;

export const hasFiles = transfer => Array.from(transfer?.types || []).includes('Files');

export const destinationLabel = ({ bucket, prefix }) =>
  `${bucket}/${prefix ? prefix.replace(/\/?$/, '/') : ''}`;

/** The bucket or folder under the pointer, else the folder the page shows, else nothing. */
export function resolveTarget(element, page) {
  const bucket = element?.closest?.('[data-drop-bucket]');
  if (bucket) return { element: bucket, bucket: bucket.dataset.dropBucket, prefix: '' };
  const folder = page.bucket && element?.closest?.(FOLDER_ROW);
  if (folder) return { element: folder, bucket: page.bucket, prefix: folder.dataset.objectKey };
  return page.bucket ? { element: null, bucket: page.bucket, prefix: page.prefix || '' } : null;
}

/**
 * {@code state()} says what a drop would meet: 'page' (no dialog), 'dialog' (the upload dialog),
 * 'blocked' (another dialog) or 'uploading'.
 */
export function createFileDrop({
  doc = document, win = window, page, state, onDrop, notify = () => {}
}) {
  let current = null;
  let ownDrag = false;
  let timer = null;

  const highlight = element => {
    if (current === element) return;
    current?.classList.remove('drop-target');
    current = element;
    current?.classList.add('drop-target');
  };

  const clear = () => {
    win.clearTimeout(timer);
    highlight(null);
    doc.body.classList.remove('is-dragging-files');
    doc.getElementById('dropZone')?.classList.remove('dragover');
  };

  const hintFor = target => {
    if (target) return `Upload to ${destinationLabel(target)}`;
    const visible = [...doc.querySelectorAll('[data-drop-bucket]')].some(el => el.getClientRects().length);
    return visible ? 'Drop onto a bucket' : 'Switch to card or list view to drop onto a bucket';
  };

  const over = event => {
    if (ownDrag || !hasFiles(event.dataTransfer)) return;
    // Also for places that take no files: otherwise the browser opens a dropped file.
    event.preventDefault();
    const mode = state();
    let accepted = true;
    if (mode === 'dialog') {
      doc.getElementById('dropZone')?.classList.add('dragover');
    } else if (mode === 'page') {
      const target = resolveTarget(event.target, page());
      accepted = Boolean(target);
      // A dashboard without buckets has nothing to point at.
      if (target || doc.querySelector(TARGETS)) {
        doc.body.classList.add('is-dragging-files');
        doc.getElementById('fileDropHint').textContent = hintFor(target);
        highlight(target?.element || null);
      }
    }
    // Refusals with a dialog open are still accepted here, so that the drop can explain itself.
    event.dataTransfer.dropEffect = accepted ? 'copy' : 'none';
    win.clearTimeout(timer);
    timer = win.setTimeout(clear, STALE_MS);
  };

  const refuse = mode => {
    if (mode === 'uploading') notify('Wait for the current upload to finish.', 'warning');
    else if (mode === 'blocked') notify('Close the open dialog before dropping files.', 'warning');
    else return false;
    return true;
  };

  const drop = async event => {
    if (ownDrag || !hasFiles(event.dataTransfer)) return;
    event.preventDefault();
    clear();
    const mode = state();
    if (refuse(mode)) return;
    const target = mode === 'page' ? resolveTarget(event.target, page()) : null;
    if (mode === 'page' && !target) return;
    const { items, unreadable, tooMany } = await collectDropped(event.dataTransfer);
    // Reading folders takes a moment, in which an upload or another dialog may have started.
    if (refuse(state())) return;
    if (tooMany) return notify(`At most ${MAX_UPLOAD_FILES} files can be uploaded at once.`, 'warning');
    if (unreadable.length) {
      notify(`${unreadable.length} could not be read and will not be uploaded, for example ${unreadable[0]}`, 'warning');
    }
    // Without a target the files join the open upload dialog.
    if (items.length) onDrop(target && { bucket: target.bucket, prefix: target.prefix }, items);
  };

  win.addEventListener('dragstart', () => { ownDrag = true; });
  win.addEventListener('dragend', () => { ownDrag = false; clear(); });
  // A dragged element that left the page never reports dragend.
  win.addEventListener('mousedown', () => { ownDrag = false; });
  win.addEventListener('dragenter', over);
  win.addEventListener('dragover', over);
  win.addEventListener('dragleave', event => { if (!event.relatedTarget) clear(); });
  win.addEventListener('drop', event => { drop(event); ownDrag = false; });
}
