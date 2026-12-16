// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// Thumbnails, hover preview and the large view for image objects in the object listing. The images
// come from the server's preview endpoint, which only serves formats it recognises by content.

import { formatObjectSize } from './bucket-search.mjs';

const PREVIEWABLE = /\.(png|jpe?g|gif|webp|bmp|avif)$/i;
const HOVER_DELAY_MS = 200;
const GAP = 16;

export const isPreviewableImage = name => PREVIEWABLE.test(name || '');

/** Whether the listing may load this image on its own (thumbnail and hover preview). */
export const showsThumbnail = (size, { enabled = false, maxBytes = 0 } = {}) =>
  enabled && size > 0 && size <= maxBytes;

export const previewPath = (bucket, key) =>
  `/api/buckets/${encodeURIComponent(bucket)}/objects/preview?${new URLSearchParams({ key })}`;

/** Beside the anchor (right if it fits, else left), vertically centred and kept inside the viewport. */
export function hoverPosition(anchor, size, viewport) {
  const clamp = (value, max) => Math.max(GAP, Math.min(value, max - GAP));
  const right = anchor.right + GAP;
  const left = right + size.width <= viewport.width - GAP ? right : anchor.left - GAP - size.width;
  return {
    left: clamp(left, viewport.width - size.width),
    top: clamp(anchor.top + anchor.height / 2 - size.height / 2, viewport.height - size.height)
  };
}

/** One floating preview shared by all rows. It lives on <body> so the table cannot clip it. */
export function createHoverPreview({ doc = document, win = window, delay = HOVER_DELAY_MS } = {}) {
  let box = null;
  let timer = null;

  const hide = () => {
    win.clearTimeout(timer);
    box?.remove();
    box = null;
  };

  const show = (anchor, { src, name, size }) => {
    hide();
    timer = win.setTimeout(() => {
      if (!anchor.isConnected) return;
      const current = doc.createElement('div');
      current.className = 'image-hover';
      current.setAttribute('aria-hidden', 'true');
      const image = doc.createElement('img');
      image.alt = '';
      const caption = doc.createElement('div');
      caption.className = 'image-hover-caption';
      const title = doc.createElement('strong');
      title.textContent = name;
      const details = doc.createElement('span');
      caption.append(title, details);
      image.addEventListener('load', () => {
        if (box !== current) return;
        details.textContent = `${image.naturalWidth} × ${image.naturalHeight} · ${formatObjectSize(size)}`;
        const position = hoverPosition(
          anchor.getBoundingClientRect(),
          { width: current.offsetWidth, height: current.offsetHeight },
          { width: win.innerWidth, height: win.innerHeight }
        );
        current.style.left = `${position.left}px`;
        current.style.top = `${position.top}px`;
        current.classList.add('is-visible');
      });
      image.src = src;
      current.append(image, caption);
      doc.body.append(current);
      box = current;
    }, delay);
  };

  /** The card opens beside {@code anchor}, which may differ from the element that is hovered. */
  const attach = (element, picture, { anchor = element, enabled = () => true } = {}) => {
    element.addEventListener('pointerenter', event => {
      if (event.pointerType !== 'touch' && enabled()) show(anchor, picture);
    });
    element.addEventListener('pointerleave', hide);
    element.addEventListener('focus', () => {
      if (element.matches(':focus-visible') && enabled()) show(anchor, picture);
    });
    element.addEventListener('blur', hide);
  };

  win.addEventListener('scroll', hide, true);
  win.addEventListener('keydown', event => { if (event.key === 'Escape') hide(); });

  return { attach, hide };
}

/**
 * Adds the preview button to an image row and, within the thumbnail rules, swaps its file icon for a
 * thumbnail. Folders and other files are left as they are.
 */
export function enhanceImageRow(row, {
  bucket, thumbnails, openPreview, hover, appUrl = path => path, onRestore = () => {}, doc = document
}) {
  const { objectKey: key, objectName, objectSize, objectDirectory } = row.dataset;
  if (objectDirectory === 'true' || !isPreviewableImage(key)) return;
  const fileName = key.slice(key.lastIndexOf('/') + 1) || objectName;
  const open = () => {
    hover.hide();
    openPreview(key);
  };

  const actions = row.cells[4]?.querySelector('div');
  if (actions) {
    const button = doc.createElement('button');
    button.type = 'button';
    button.className = 'btn-icon';
    button.title = 'Preview';
    button.setAttribute('aria-label', `Preview ${fileName}`);
    button.addEventListener('click', open);
    const icon = doc.createElement('i');
    icon.setAttribute('data-icon', 'eye');
    button.append(icon);
    actions.prepend(button);
  }

  const content = row.cells[1]?.firstElementChild;
  const fileIcon = content?.firstElementChild;
  if (!fileIcon) return;
  // The name opens the large view too; keyboard users have the preview button for that.
  const label = content.lastElementChild;
  label.className = `${label.className || ''} image-name`.trim();
  label.addEventListener('click', open);
  label.title = fileName;

  if (!showsThumbnail(Number(objectSize), thumbnails)) return;
  const src = appUrl(previewPath(bucket, key));

  const thumbnail = doc.createElement('button');
  thumbnail.type = 'button';
  thumbnail.className = 'image-thumb';
  thumbnail.setAttribute('aria-label', `Preview ${fileName}`);
  thumbnail.addEventListener('click', open);
  const image = doc.createElement('img');
  image.alt = '';
  image.loading = 'lazy';
  image.decoding = 'async';

  let failed = false;
  // A file that is not really an image keeps the plain icon and gets no hover preview.
  image.addEventListener('error', () => {
    failed = true;
    hover.hide();
    thumbnail.replaceWith(fileIcon);
    onRestore();
  });
  image.src = src;
  thumbnail.append(image);
  fileIcon.replaceWith(thumbnail);

  // Beside the file name, so the card never covers the row it belongs to.
  const picture = { src, name: fileName, size: Number(objectSize) };
  hover.attach(thumbnail, picture, { anchor: label });
  if (label !== thumbnail) hover.attach(label, picture, { anchor: label, enabled: () => !failed });
}
