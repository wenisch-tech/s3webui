// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// The preview button and clickable name that a file row gets when its content can be looked at.

export function addRowPreview(row, { title, icon, open, nameClass = 'previewable-name', doc = document }) {
  const { objectKey: key, objectName } = row.dataset;
  const fileName = key.slice(key.lastIndexOf('/') + 1) || objectName;

  const actions = row.cells[4]?.querySelector('div');
  if (actions) {
    const button = doc.createElement('button');
    button.type = 'button';
    button.className = 'btn-icon';
    button.title = title;
    button.setAttribute('aria-label', `${title} ${fileName}`);
    button.addEventListener('click', () => open(key));
    const image = doc.createElement('i');
    image.setAttribute('data-icon', icon);
    button.append(image);
    actions.prepend(button);
  }

  const label = row.cells[1]?.firstElementChild?.lastElementChild;
  if (!label) return;
  label.className = `${label.className || ''} ${nameClass}`.trim();
  label.addEventListener('click', () => open(key));
}
