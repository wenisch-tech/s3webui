// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// Deleting a bucket asks for its name, so the wrong row or tab cannot cost anyone their data.

export const nameMatches = (typed, name) => Boolean(name) && typed.trim() === name;

export function initDeleteBucket({ doc = document, request, describe, open, close }) {
  const byId = id => doc.getElementById(id);
  if (!byId('deleteBucketModal')) return null;
  let bucket = '';
  let done = () => {};

  const sync = () => {
    byId('deleteBucketConfirm').disabled = !nameMatches(byId('deleteBucketTyped').value, bucket);
    byId('deleteBucketLabel').textContent = byId('deleteBucketForce').checked ? 'Delete bucket and all files' : 'Delete bucket';
  };
  const showError = text => {
    byId('deleteBucketError').textContent = text;
    byId('deleteBucketError').classList.toggle('hidden', !text);
  };

  byId('deleteBucketTyped').addEventListener('input', sync);
  byId('deleteBucketForce').addEventListener('change', sync);
  byId('deleteBucketConfirm').addEventListener('click', () => {
    if (!nameMatches(byId('deleteBucketTyped').value, bucket)) return;
    const force = byId('deleteBucketForce').checked;
    showError('');
    request(`/api/buckets/${encodeURIComponent(bucket)}${force ? '?force=true' : ''}`, { method: 'DELETE' })
      .then(async response => {
        if (!response.ok) return showError(await describe(response, 'The bucket was not deleted'));
        close('deleteBucketModal');
        done(bucket);
      })
      .catch(error => showError(error.message));
  });

  return (name, onDeleted) => {
    bucket = name;
    done = onDeleted;
    doc.querySelectorAll('[data-delete-bucket-name]').forEach(element => { element.textContent = name; });
    byId('deleteBucketTyped').value = '';
    byId('deleteBucketForce').checked = false;
    showError('');
    sync();
    open('deleteBucketModal');
  };
}
