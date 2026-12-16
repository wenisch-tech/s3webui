// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
const basePath = (document.querySelector('meta[name="s3webui-base-path"]')?.content || '')
  .replace(/\/+$/, '');

export const appUrl = path =>
  path.startsWith('/') && !path.startsWith('//') ? `${basePath}${path}` : path;
