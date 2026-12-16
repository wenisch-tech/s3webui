// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// Sends one file to the server, as a single request or in parts, and can be stopped part-way.

export const PART_SIZE = 5 * 1024 * 1024;

export const stoppedError = () => Object.assign(new Error('Not uploaded'), { stopped: true });

export function createTransfer({ request, appUrl, csrfToken, describe, createXhr = () => new XMLHttpRequest(), partSize = PART_SIZE }) {
  const send = (method, path, body, { signal, progress, contentType, headers = {} }) => new Promise((resolve, reject) => {
    if (signal.aborted) return reject(stoppedError());
    const xhr = createXhr();
    const stop = () => xhr.abort();
    const settle = (action, value) => {
      signal.removeEventListener('abort', stop);
      action(value);
    };
    xhr.upload.onprogress = event => { if (event.lengthComputable) progress(event.loaded); };
    xhr.onload = () => (xhr.status >= 200 && xhr.status < 300
      ? settle(resolve, xhr.responseText)
      : settle(reject, new Error(describe({ status: xhr.status, code: xhr.getResponseHeader('X-S3-Error-Code') || '', message: xhr.responseText }))));
    xhr.onerror = () => settle(reject, new Error('Network error'));
    xhr.onabort = () => settle(reject, stoppedError());
    signal.addEventListener('abort', stop);
    xhr.open(method, appUrl(path));
    const token = csrfToken();
    if (token) xhr.setRequestHeader('X-XSRF-TOKEN', token);
    if (contentType) xhr.setRequestHeader('Content-Type', contentType);
    Object.entries(headers).forEach(([name, value]) => xhr.setRequestHeader(name, value));
    xhr.send(body);
  });

  async function inParts(base, key, file, { signal, progress, headers }) {
    const encodedKey = encodeURIComponent(key);
    // Not abortable on purpose: without its id the upload could not be cleaned up.
    const init = await request(`${base}/multipart/initiate?key=${encodedKey}&contentType=${encodeURIComponent(file.type || 'application/octet-stream')}`, { method: 'POST' });
    if (!init.ok) throw new Error('Failed to initiate multipart upload');
    const { uploadId } = await init.json();
    try {
      const parts = [];
      let loaded = 0;
      for (let number = 1; number <= Math.ceil(file.size / partSize); number++) {
        const blob = file.slice((number - 1) * partSize, Math.min(number * partSize, file.size));
        const answer = await send('PUT', `${base}/multipart/part?key=${encodedKey}&uploadId=${encodeURIComponent(uploadId)}&partNumber=${number}`,
          blob, { signal, progress: amount => progress(loaded + amount), contentType: 'application/octet-stream' });
        loaded += blob.size;
        parts.push({ partNumber: number, eTag: JSON.parse(answer).eTag });
      }
      if (signal.aborted) throw stoppedError();
      const done = await request(`${base}/multipart/complete?key=${encodedKey}`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', ...headers },
        body: JSON.stringify({ uploadId, parts })
      });
      if (!done.ok) throw new Error('Failed to complete multipart upload');
    } catch (error) {
      // Parts left behind take up storage until someone removes them.
      await request(`${base}/multipart/abort?key=${encodedKey}&uploadId=${encodeURIComponent(uploadId)}`, { method: 'DELETE' }).catch(() => {});
      throw error;
    }
  }

  // path is where the file goes below the destination; it names the folders of a folder upload.
  // Files of one batch share a history entry.
  return async ({ bucket, prefix }, file, { signal, progress, path = file.name, batch }) => {
    const headers = batch ? { 'X-Upload-Batch': batch } : {};
    if (signal.aborted) throw stoppedError();
    const base = `/api/buckets/${encodeURIComponent(bucket)}`;
    if (file.size > partSize) {
      const folder = prefix ? prefix.replace(/\/?$/, '/') : '';
      return inParts(base, `${folder}${path}`, file, { signal, progress, headers });
    }
    const slash = path.lastIndexOf('/');
    // The server appends the file name to the prefix, so the folders travel in the prefix.
    const destination = slash < 0 ? prefix
      : `${prefix ? prefix.replace(/\/?$/, '/') : ''}${path.slice(0, slash + 1)}`;
    const form = new FormData();
    form.append('file', file, path.slice(slash + 1));
    await send('POST', `${base}/objects/upload?prefix=${encodeURIComponent(destination)}`, form, { signal, progress, headers });
  };
}
