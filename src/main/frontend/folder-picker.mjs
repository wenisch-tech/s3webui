// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// Choosing a destination folder for Move and Copy by browsing, with typing left for new folders.

export const cleanPath = path => String(path || '').split('/').map(part => part.trim()).filter(Boolean).join('/');
export const asPrefix = path => (cleanPath(path) ? `${cleanPath(path)}/` : '');

export function folderCrumbs(path) {
  const parts = cleanPath(path).split('/').filter(Boolean);
  return parts.map((name, index) => ({ name, path: parts.slice(0, index + 1).join('/') }));
}

/** Why these items cannot go to this destination, or null when they can. */
export function destinationProblem({ bucket, path, sourceBucket, sourcePrefix, keys }) {
  if (bucket !== sourceBucket) return null;
  const prefix = asPrefix(path);
  if (prefix === asPrefix(sourcePrefix)) return 'The items are already in this folder. Choose another one.';
  const folder = keys.find(key => key.endsWith('/') && prefix.startsWith(key));
  return folder ? 'A folder cannot be moved or copied into itself.' : null;
}

export function createFolderPicker({ input, list, crumbs, listFolders, bucket, onChange, doc = document }) {
  let latest = 0;

  const button = (label, className, action) => {
    const element = doc.createElement('button');
    element.type = 'button';
    element.className = className;
    element.textContent = label;
    element.addEventListener('click', action);
    return element;
  };

  const message = text => {
    const item = doc.createElement('li');
    item.className = 'folder-picker-note';
    item.textContent = text;
    list.replaceChildren(item);
  };

  const renderCrumbs = path => {
    const steps = [{ name: bucket(), path: '' }, ...folderCrumbs(path)];
    crumbs.replaceChildren(...steps.flatMap((step, index) => {
      const crumb = button(step.name, 'folder-crumb', () => open(step.path));
      if (index === steps.length - 1) crumb.setAttribute('aria-current', 'location');
      return index ? [doc.createTextNode('/'), crumb] : [crumb];
    }));
  };

  async function open(path) {
    const request = ++latest;
    input.value = cleanPath(path);
    renderCrumbs(path);
    onChange();
    message('Loading folders…');
    try {
      const folders = await listFolders(bucket(), asPrefix(path));
      if (request !== latest) return;
      if (!folders.length) return message('No folders inside this one.');
      list.replaceChildren(...folders.map(folder => {
        const item = doc.createElement('li');
        const entry = button(folder.name, 'folder-entry', () => open(folder.prefix));
        const icon = doc.createElement('i');
        icon.setAttribute('data-icon', 'folder');
        entry.prepend(icon);
        item.append(entry);
        return item;
      }));
      globalThis.refreshIcons?.();
    } catch (error) {
      if (request === latest) message(error.message);
    }
  }

  return { open };
}
