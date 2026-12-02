import { appUrl } from './url.js';
import { createFileDrop, destinationLabel } from './file-drop.mjs';
import { summarizeUpload } from './upload-result.mjs';

let pendingFiles = [], reloadAfterUploadClose = false, uploading = false;
// Where the dialog uploads to: the folder on screen, or the bucket or folder files were dropped on.
let target = { bucket: '', prefix: '' };
const folderPrefix = prefix => (prefix ? prefix.replace(/\/?$/, '/') : '');
function setTarget(next) { target = next; const title = document.getElementById('uploadTitle'); if (title) title.textContent = `Upload to ${destinationLabel(target)}`; }
const partSize = 5 * 1024 * 1024;
const bytes = value => value < 1024 ? `${value} B` : value < 1048576 ? `${(value / 1024).toFixed(1)} KB` : `${(value / 1048576).toFixed(1)} MB`;
const escape = value => String(value).replace(/[&<>"']/g, char => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[char]));
window.handleFileSelect = input => { addFiles([...input.files]); input.value = ''; };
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
function addFiles(files) { if (!uploading && document.getElementById('uploadModal')?.classList.contains('is-uploading')) window.prepareNextUploadBatch(); files.forEach(file => { if (!pendingFiles.some(item => item.name === file.name && item.size === file.size)) pendingFiles.push(file); }); renderFiles(); }
window.removeFile = index => { pendingFiles.splice(index, 1); renderFiles(); };
window.clearFiles = () => { pendingFiles = []; renderFiles(); };
function renderFiles() { const list = document.getElementById('fileList'); if (!list) return; list.innerHTML = pendingFiles.map((file, index) => `<div class="upload-item" id="upload-item-${index}"><div class="min-w-0 flex-1"><div class="flex justify-between gap-3"><span class="truncate text-sm font-semibold">${escape(file.name)}</span><span class="shrink-0 text-xs text-slate-500">${bytes(file.size)}</span></div><div class="progress hidden" id="progress-bar-wrap-${index}"><div class="progress-bar" id="progress-bar-${index}" style="width:0%"></div></div><div class="mt-1 hidden text-xs text-slate-500" id="progress-text-${index}"></div></div><button type="button" class="upload-remove" onclick="removeFile(${index})" aria-label="Remove ${escape(file.name)}" title="Remove"><i data-icon="x-mark"></i></button></div>`).join(''); updateUploadSummary(); window.refreshIcons?.(); }
function updateUploadSummary() { const count = pendingFiles.length, label = `${count} file${count === 1 ? '' : 's'}`; document.getElementById('uploadSummary')?.classList.toggle('hidden', !count); document.getElementById('dropZone')?.classList.toggle('compact', count > 0); const set = (id, text) => { const el = document.getElementById(id); if (el) el.textContent = text; }; set('uploadCount', label); set('uploadTotal', `· ${bytes(pendingFiles.reduce((sum, file) => sum + file.size, 0))}`); set('startUploadLabel', count ? `Upload ${label}` : 'Upload'); }
window.resetUploadModal = () => { setTarget({ bucket: window.BUCKET, prefix: window.PREFIX || '' }); document.getElementById('uploadAnotherBtn').classList.add('hidden'); showFinished(false); document.getElementById('uploadModal')?.classList.remove('is-uploading'); reloadAfterUploadClose = false; pendingFiles = []; renderFiles(); document.getElementById('overallProgressArea').classList.add('hidden'); document.getElementById('startUploadBtn').disabled = false; };
// "Upload more" must keep the pending reload: files from the earlier batch are still missing from the list.
window.prepareNextUploadBatch = () => { const reload = reloadAfterUploadClose, destination = target; window.resetUploadModal(); setTarget(destination); reloadAfterUploadClose = reload; };
window.startUpload = async () => { if (!pendingFiles.length) return window.showToast('Please select at least one file.', 'warning'); const button = document.getElementById('startUploadBtn'); button.disabled = true; uploading = true; document.getElementById('uploadModal').classList.add('is-uploading'); document.getElementById('overallProgressArea').classList.remove('hidden'); let uploaded = 0, succeeded = 0; const results = [], batchTarget = target; const total = pendingFiles.reduce((sum, file) => sum + file.size, 0); for (let index = 0; index < pendingFiles.length; index++) { const file = pendingFiles[index], bar = document.getElementById(`progress-bar-${index}`), wrap = document.getElementById(`progress-bar-wrap-${index}`), text = document.getElementById(`progress-text-${index}`); wrap.classList.remove('hidden'); text.classList.remove('hidden'); const progress = loaded => { bar.style.width = `${Math.round(loaded / file.size * 100)}%`; text.textContent = `${bytes(loaded)} / ${bytes(file.size)}`; const percentage = Math.round((uploaded + loaded) / total * 100); document.getElementById('overallProgressBar').style.width = `${percentage}%`; document.getElementById('overallStatus').textContent = `File ${index + 1} of ${pendingFiles.length} · ${percentage}% — ${bytes(uploaded + loaded)} / ${bytes(total)}`; }; progress(0); try { const destination = batchTarget; if (file.size <= partSize) await simpleUpload(destination, file, progress); else await multipartUpload(destination.bucket, `${folderPrefix(destination.prefix)}${file.name}`, file, progress); uploaded += file.size; succeeded++; results.push({ name: file.name, size: file.size }); text.textContent = 'Done'; } catch (error) { results.push({ name: file.name, size: file.size, error: error.message }); text.textContent = `Failed: ${error.message}`; } } uploading = false; button.disabled = false; document.getElementById('uploadAnotherBtn').classList.remove('hidden'); showResult(results, batchTarget);
  // The result screen lists every failure; one message is enough for someone who closed the dialog meanwhile.
  const failures = results.filter(result => result.error).length;
  if (failures && document.getElementById('uploadModal').classList.contains('hidden')) window.showToast(`${failures} of ${results.length} files failed to upload`, 'danger');
  if (succeeded > 0) reloadAfterUploadClose = true; };
function simpleUpload({ bucket, prefix }, file, progress) { return new Promise((resolve, reject) => { const xhr = new XMLHttpRequest(), form = new FormData(); form.append('file', file, file.name); xhr.upload.onprogress = event => { if (event.lengthComputable) progress(event.loaded); }; xhr.onload = () => xhr.status >= 200 && xhr.status < 300 ? resolve() : reject(Error(`HTTP ${xhr.status}`)); xhr.onerror = () => reject(Error('Network error')); xhr.open('POST', appUrl(`/api/buckets/${encodeURIComponent(bucket)}/objects/upload?prefix=${encodeURIComponent(prefix)}`)); setCsrfHeader(xhr); xhr.send(form); }); }
async function multipartUpload(bucket, key, file, progress) { const init = await apiFetch(`/api/buckets/${encodeURIComponent(bucket)}/multipart/initiate?key=${encodeURIComponent(key)}&contentType=${encodeURIComponent(file.type || 'application/octet-stream')}`, {method:'POST'}); if (!init.ok) throw Error('Failed to initiate multipart upload'); const {uploadId} = await init.json(), parts = []; let loaded = 0; for (let number = 1; number <= Math.ceil(file.size / partSize); number++) { const blob = file.slice((number - 1) * partSize, Math.min(number * partSize, file.size)); const eTag = await uploadPart(bucket, key, uploadId, number, blob, amount => progress(loaded + amount)); loaded += blob.size; parts.push({partNumber:number,eTag}); } const done = await apiFetch(`/api/buckets/${encodeURIComponent(bucket)}/multipart/complete?key=${encodeURIComponent(key)}`, {method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({uploadId,parts})}); if (!done.ok) throw Error('Failed to complete multipart upload'); }
function uploadPart(bucket, key, uploadId, part, blob, progress) { return new Promise((resolve, reject) => { const xhr = new XMLHttpRequest(); xhr.upload.onprogress = event => { if(event.lengthComputable) progress(event.loaded); }; xhr.onload = () => xhr.status >= 200 && xhr.status < 300 ? resolve(JSON.parse(xhr.responseText).eTag) : reject(Error(`HTTP ${xhr.status}`)); xhr.onerror = () => reject(Error('Network error')); xhr.open('PUT', appUrl(`/api/buckets/${encodeURIComponent(bucket)}/multipart/part?key=${encodeURIComponent(key)}&uploadId=${encodeURIComponent(uploadId)}&partNumber=${part}`)); setCsrfHeader(xhr); xhr.setRequestHeader('Content-Type','application/octet-stream'); xhr.send(blob); }); }
function setCsrfHeader(xhr) { const token=window.csrfToken?.(); if(token) xhr.setRequestHeader('X-XSRF-TOKEN',token); }
document.addEventListener('s3webui:dialogclosed', event => { if (event.target.id === 'uploadModal' && reloadAfterUploadClose) location.reload(); });

/** Opens the upload dialog for a destination with these files listed; the user starts the upload. */
function openUploadDialog(destination, files) {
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
    onDrop: (destination, files) => {
      if (destination) return openUploadDialog(destination, files);
      // The dialog is already open.
      addFiles(files);
    }
  });
}
