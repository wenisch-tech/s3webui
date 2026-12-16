// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// Connects the Parquet reader library to the range endpoint.

import { cachedAsyncBuffer, parquetMetadataAsync, parquetReadObjects } from 'hyparquet';
import { decompress as zstd } from 'fzstd';
// Imported one by one: the package's codec map loads a WebAssembly Snappy decoder as soon as it is
// imported, which the desktop WebView may not support. hyparquet decodes Snappy in JavaScript itself.
import { decompressBrotli } from 'hyparquet-compressors/src/brotli.js';
import { gunzip } from 'hyparquet-compressors/src/gzip.js';
import { decompressLz4, decompressLz4Raw } from 'hyparquet-compressors/src/lz4.js';
import { openRangeBuffer } from './parquet-reader.mjs';

export const compressors = {
  GZIP: (input, length) => gunzip(input, new Uint8Array(length)),
  BROTLI: decompressBrotli,
  ZSTD: input => zstd(input),
  LZ4: decompressLz4,
  LZ4_RAW: decompressLz4Raw
};

export async function openParquet(url, options) {
  const buffer = await openRangeBuffer(url, options);
  // Paging within one row group needs the same column chunks again.
  const file = cachedAsyncBuffer(buffer, { minSize: 0 });
  const metadata = await parquetMetadataAsync(file);
  return {
    metadata,
    size: buffer.byteLength,
    readRows: (columns, rowStart, rowEnd) =>
      parquetReadObjects({ file, metadata, compressors, columns, rowStart, rowEnd })
  };
}
