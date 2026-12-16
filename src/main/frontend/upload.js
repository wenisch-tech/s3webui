// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
import { appUrl } from './url.js';
import { createFileDrop, destinationLabel } from './file-drop.mjs';
import { summarizeUpload } from './upload-result.mjs';
import { describeFailure } from './errors.mjs';
import { createTransfer } from './upload-transfer.mjs';
import { runParallel } from './parallel.mjs';
import { fromSelection, MAX_UPLOAD_FILES } from './folder-files.mjs';

// Browsers open about six connections per server; this leaves some for the rest of the page.
const PARALLEL_UPLOADS = 4;
let pendingFiles = [], reloadAfterUploadClose = false, uploading = false, stopper = null;
// Where the dialog uploads to: the folder on screen, or the bucket or folder files were dropped on.
let target = { bucket: '', prefix: '' };
const folderPrefix = prefix => (prefix ? prefix.replace(/\/?$/, '/') : '');
function setTarget(next) { target = next; const title = document.getElementById('uploadTitle'); if (title) title.textContent = `Upload to ${destinationLabel(target)}`; }
const bytes = value => value < 1024 ? `${value} B` : value < 1048576 ? `${(value / 1024).toFixed(1)} KB` : `${(value / 1048576).toFixed(1)} MB`;
const escape = value => String(value).replace(/[&<>"']/g, char => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[char]));
window.handleFileSelect = input => { addFiles(fromSelection(input.files)); input.value = ''; };
// A finished batch has nothing left to cancel or upload, only to close.
function showFinished(finished) { document.getElementById('uploadModal').classList.toggle('is-finished', finished); document.getElementById('uploadResult').classList.toggle('hidden', !finished); document.getElementById('uploadDoneBtn').classList.toggle('hidden', !finished); ['uploadCancelBtn', 'startUploadBtn'].forEach(id => document.getElementById(id).classList.toggle('hidden', finished)); }
function showResult(results, destination) {
  const summary = summarizeUpload(results, destinationLabel(destination));
  const panel = document.getElementById('uploadResult');
  panel.dataset.tone = summary.tone;
  panel.querySelector('.upload-result-badge [data-icon]').setAttribute('data-icon', summary.icon);
  document.getElementById('uploadResultTitle').textContent = summary.title;
  document.getElementById('uploadResultText').textContent = summary.text;
  document.getElementById('uploadResultList').replaceChildren(...summary.items.map(item => {
    const row = document.createElement('li');
    row.classList.toggle('failed', item.failed);
    const icon = document.createElement('i');
    icon.setAttribute('data-icon', item.failed ? 'x-mark' : 'check');
    const name = document.createElement('span');
    name.textContent = name.title = item.name;
    const detail = document.createElement('small');
    detail.textContent = item.detail;
    row.append(icon, name, detail);
    return row;
  }));
  document.getElementById('uploadTitle').textContent = 'Upload finished';
  showFinished(true);
  window.refreshIcons?.();
  document.getElementById('uploadDoneBtn').focus();
}
// Files chosen or dropped after a finished batch start the next one.
function addFiles(items) {
  if (!uploading && document.getElementById('uploadModal')?.classList.contains('is-uploading')) window.prepareNextUploadBatch();
  // One file per path, the latest one: two sent at once to the same key could end as either.
  const byPath = new Map([...pendingFiles, ...items].map(item => [item.path, item]));
  if (byPath.size > MAX_UPLOAD_FILES) {
    return window.showToast(`At most ${MAX_UPLOAD_FILES} files can be uploaded at once.`, 'warning');
  }
  pendingFiles = [...byPath.values()];
  renderFiles();
}
window.removeFile = index => { pendingFiles.splice(index, 1); renderFiles(); };
window.clearFiles = () => { pendingFiles = []; renderFiles(); };
function renderFiles() { const list = document.getElementById('fileList'); if (!list) return; list.innerHTML = pendingFiles.map(({ file, path }, index) => `<div class="upload-item" id="upload-item-${index}"><div class="min-w-0 flex-1"><div class="flex justify-between gap-3"><span class="truncate text-sm font-semibold" title="${escape(path)}">${escape(path)}</span><span class="shrink-0 text-xs text-slate-500">${bytes(file.size)}</span></div><div class="progress hidden" id="progress-bar-wrap-${index}"><div class="progress-bar" id="progress-bar-${index}" style="width:0%"></div></div><div class="mt-1 hidden text-xs text-slate-500" id="progress-text-${index}"></div></div><button type="button" class="upload-remove" onclick="removeFile(${index})" aria-label="Remove ${escape(path)}" title="Remove"><i data-icon="x-mark"></i></button></div>`).join(''); updateUploadSummary(); window.refreshIcons?.(); }
function updateUploadSummary() { const count = pendingFiles.length, label = `${count} file${count === 1 ? '' : 's'}`; document.getElementById('uploadSummary')?.classList.toggle('hidden', !count); document.getElementById('dropZone')?.classList.toggle('compact', count > 0); const set = (id, text) => { const el = document.getElementById(id); if (el) el.textContent = text; }; set('uploadCount', label); set('uploadTotal', `· ${bytes(pendingFiles.reduce((sum, { file }) => sum + file.size, 0))}`); set('startUploadLabel', count ? `Upload ${label}` : 'Upload'); }
window.resetUploadModal = () => { if (uploading) return showProgressButton(false); setTarget({ bucket: window.BUCKET, prefix: window.PREFIX || '' }); document.getElementById('uploadAnotherBtn').classList.add('hidden'); showFinished(false); document.getElementById('uploadModal')?.classList.remove('is-uploading'); reloadAfterUploadClose = false; pendingFiles = []; renderFiles(); document.getElementById('overallProgressArea').classList.add('hidden'); document.getElementById('startUploadBtn').disabled = false; document.getElementById('uploadCancelBtn').textContent = 'Cancel'; };
// "Upload more" must keep the pending reload: files from the earlier batch are still missing from the list.
window.prepareNextUploadBatch = () => { const reload = reloadAfterUploadClose, destination = target; window.resetUploadModal(); setTarget(destination); reloadAfterUploadClose = reload; };
const transfer = createTransfer({ request: (...args) => window.apiFetch(...args), appUrl, csrfToken: () => window.csrfToken?.(), describe: describeFailure });

// While a batch runs, the footer button stops it and the dialog can be hidden behind a progress button.
function setRunning(running) {
  uploading = running;
  document.getElementById('uploadCancelBtn').textContent = running ? 'Stop upload' : 'Cancel';
  document.getElementById('startUploadBtn').disabled = running;
  if (!running) showProgressButton(false);
}
function showProgressButton(visible) { document.getElementById('uploadProgressBtn')?.classList.toggle('hidden', !visible); }

window.cancelUpload = async () => {
  if (!uploading) return window.closeDialog('uploadModal');
  const batch = stopper;
  const confirmed = await window.confirmAction({
    title: 'Stop upload?',
    message: 'Files that are already uploaded stay in the bucket. The rest are not uploaded.',
    action: 'Stop upload',
    dismiss: 'Keep uploading'
  });
  // The batch may have finished while the question was open.
  if (confirmed && uploading && batch === stopper) batch.abort();
};

window.startUpload = async () => {
  if (uploading) return;
  if (!pendingFiles.length) return window.showToast('Please select at least one file.', 'warning');
  stopper = new AbortController();
  const { signal } = stopper;
  setRunning(true);
  const modal = document.getElementById('uploadModal');
  modal.classList.add('is-uploading');
  document.getElementById('overallProgressArea').classList.remove('hidden');
  const results = [], batch = [...pendingFiles], destination = target;
  const total = batch.reduce((sum, { file }) => sum + file.size, 0);
  const say = text => { document.getElementById('overallStatus').textContent = text; };
  // Not randomUUID(): browsers offer it over HTTPS only. The id just has to differ between batches.
  const batchId = batch.length > 1 ? `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}` : null;
  let sent = 0, finished = 0;
  const overall = () => {
    const percentage = total ? Math.min(100, Math.round(sent / total * 100)) : 100;
    const count = `${finished} of ${batch.length} files`;
    document.getElementById('overallProgressBar').style.width = `${percentage}%`;
    say(`${count} · ${percentage}% — ${bytes(sent)} / ${bytes(total)}`);
    document.getElementById('uploadProgressLabel').textContent = `Uploading ${count} · ${percentage}%`;
  };
  overall();
  await runParallel(batch, PARALLEL_UPLOADS, async ({ file, path }, index) => {
    const bar = document.getElementById(`progress-bar-${index}`), wrap = document.getElementById(`progress-bar-wrap-${index}`), text = document.getElementById(`progress-text-${index}`);
    let counted = 0;
    const progress = loaded => {
      // A request reports a little more than the file, for the form around it.
      const current = Math.min(loaded, file.size);
      sent += current - counted;
      counted = current;
      bar.style.width = `${file.size ? Math.round(current / file.size * 100) : 100}%`;
      text.textContent = `${bytes(current)} / ${bytes(file.size)}`;
      overall();
    };
    try {
      if (!signal.aborted) {
        wrap.classList.remove('hidden');
        text.classList.remove('hidden');
        progress(0);
      }
      await transfer(destination, file, { signal, progress, path, batch: batchId });
      progress(file.size);
      results[index] = { name: path, size: file.size };
      text.textContent = 'Done';
    } catch (error) {
      const stopped = signal.aborted;
      results[index] = { name: path, size: file.size, stopped, error: stopped ? 'Not uploaded' : error.message };
      text.textContent = stopped ? 'Not uploaded' : `Failed: ${error.message}`;
    }
    finished++;
    overall();
  });
  // A question about stopping is moot once the batch has ended.
  if (!document.getElementById('confirmDialog').classList.contains('hidden')) window.closeDialog('confirmDialog');
  setRunning(false);
  document.getElementById('uploadAnotherBtn').classList.remove('hidden');
  showResult(results, destination);
  const succeeded = results.some(result => !result.error);
  // A stopped request may still have reached the server, so the list is read again either way.
  const changed = succeeded || signal.aborted;
  if (modal.classList.contains('hidden')) {
    const summary = summarizeUpload(results, destinationLabel(destination));
    window.showToast(`${summary.title.replace(/!$/, '')}: ${summary.text}`, summary.tone === 'success' ? 'success' : 'danger');
    if (changed) window.refreshPage();
  } else if (changed) {
    reloadAfterUploadClose = true;
  }
};

window.isUploading = () => uploading;
// Leaving the page would silently drop whatever has not been sent yet.
window.addEventListener('beforeunload', event => { if (uploading) { event.preventDefault(); event.returnValue = ''; } });
document.addEventListener('s3webui:dialogclosed', event => { if (event.target.id === 'uploadModal' && uploading) showProgressButton(true); });
window.showUploadProgress = () => { showProgressButton(false); window.openDialog('uploadModal'); };
document.addEventListener('s3webui:dialogclosed', event => { if (event.target.id === 'uploadModal' && reloadAfterUploadClose) { reloadAfterUploadClose = false; window.refreshPage(); } });

/** Opens the upload dialog for a destination with these files listed; the user starts the upload. */
function openUploadDialog(destination, files) {
  // Only the page's own folder has been checked; elsewhere storage answers.
  const here = destination.bucket === window.BUCKET && (destination.prefix || '') === (window.PREFIX || '');
  if (here && window.keyDenies?.('write')) return;
  window.resetUploadModal();
  setTarget(destination);
  addFiles(files);
  window.openDialog('uploadModal');
}

function dropState() {
  if (uploading) return 'uploading';
  const open = [...document.querySelectorAll('.modal-backdrop:not(.hidden)')];
  if (!open.length) return 'page';
  return open.at(-1).id === 'uploadModal' ? 'dialog' : 'blocked';
}

if (document.getElementById('fileDropOverlay')) {
  createFileDrop({
    page: () => ({ bucket: window.BUCKET, prefix: window.PREFIX }),
    state: dropState,
    notify: (message, type) => window.showToast(message, type),
    onDrop: (destination, items) => {
      if (destination) return openUploadDialog(destination, items);
      // The dialog is already open.
      addFiles(items);
    }
  });
}
