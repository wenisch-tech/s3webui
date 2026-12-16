// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
// Turns a failed request into a sentence that names the problem and, where there is one, the way out.

const NOT_ALLOWED = 'The S3 key in use is not allowed to do this. Switch keys, or ask an administrator for access.';
const BAD_KEY = 'The storage server rejected the S3 key. Check its access key and secret key.';
const BY_CODE = {
  AccessDenied: NOT_ALLOWED,
  InvalidAccessKeyId: BAD_KEY,
  SignatureDoesNotMatch: BAD_KEY,
  BucketAlreadyExists: 'That bucket name is already taken. Choose another name.',
  BucketAlreadyOwnedByYou: 'You already have a bucket with that name.',
  BucketNotEmpty: 'The bucket still has files in it. Delete them first, or choose to delete them with the bucket.',
  InvalidBucketName: 'Use 3 to 63 lowercase letters, numbers, dots or hyphens, starting and ending with a letter or number.',
  NoSuchBucket: 'This bucket no longer exists. Reload the page to see the current list.',
  NoSuchKey: 'This file no longer exists. Reload the page to see the current list.',
  EntityTooLarge: 'The file is larger than the storage server accepts.',
  SlowDown: 'The storage server is busy. Wait a moment and try again.'
};
const UNREACHABLE = /unable to execute http request|connection (refused|reset|timed out)|connect to .+ failed|unknownhost|connect timed out/i;

// The SDK appends request metadata that helps nobody reading a toast.
const strip = text => String(text || '')
  .replace(/\s*\((Service|SDK Attempt Count)[^()]*(\([^()]*\)[^()]*)*\)/g, '')
  .trim();

export function describeFailure({ status = 0, code = '', message = '' } = {}) {
  if (BY_CODE[code]) return BY_CODE[code];
  if (UNREACHABLE.test(message)) return 'Could not reach the storage server. Check that it is running and that the endpoint URL is right.';
  const text = strip(message);
  // A proxy's error page, or a bare Java class name, says nothing to the reader.
  if (!text || text.startsWith('<') || /^[A-Za-z]*(Exception|Error)$/.test(text) || text === 'Internal Server Error') {
    if (status === 403) return NOT_ALLOWED;
    return status ? `The server answered with an error (HTTP ${status}). Try again in a moment.` : 'Something went wrong. Try again in a moment.';
  }
  return text;
}

export const failureMessage = (action, failure) => `${action}. ${describeFailure(failure)}`;
