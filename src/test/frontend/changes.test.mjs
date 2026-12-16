// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
import test from 'node:test';
import assert from 'node:assert/strict';
import { describeFailure, failureMessage } from '../../main/frontend/errors.mjs';
import { createBusyTracker } from '../../main/frontend/busy.mjs';
import { createPageRefresher } from '../../main/frontend/refresh.mjs';
import { asPrefix, destinationProblem, folderCrumbs } from '../../main/frontend/folder-picker.mjs';
import { nameMatches } from '../../main/frontend/delete-bucket.mjs';

test('known error codes become an explanation with a way out', () => {
  assert.match(describeFailure({ status: 409, code: 'BucketNotEmpty', message: 'x' }), /Delete them first/);
  assert.match(failureMessage('The file was not deleted', { status: 403 }), /^The file was not deleted\. .*not allowed/);
});

test('SDK noise, connection failures and error pages are not shown raw', () => {
  assert.equal(describeFailure({ status: 400, message: 'Bad rule (Service: S3, Status Code: 400, Request ID: abc) (SDK Attempt Count: 1)' }), 'Bad rule');
  assert.match(describeFailure({ status: 500, message: 'Unable to execute HTTP request: Connect to localhost:9000 failed' }), /Could not reach/);
  assert.match(describeFailure({ status: 502, message: '<html>Bad gateway</html>' }), /HTTP 502/);
  assert.match(describeFailure({ status: 500, message: 'NullPointerException' }), /HTTP 500/);
  assert.equal(describeFailure({ status: 400, message: 'Every lifecycle rule needs an ID' }), 'Every lifecycle rule needs an ID');
});

const control = () => {
  const attributes = new Map();
  return {
    setAttribute: (name, value) => attributes.set(name, value),
    getAttribute: name => attributes.get(name) ?? null,
    removeAttribute: name => attributes.delete(name)
  };
};
const click = button => {
  const event = { stopped: false, target: { closest: () => button }, preventDefault() {}, stopImmediatePropagation() { this.stopped = true; } };
  return event;
};

test('the clicked button is busy until its request settles and ignores further clicks', async () => {
  const timers = [];
  const busy = createBusyTracker({ schedule: callback => timers.push(callback) });
  const button = control();
  let finish;
  busy.capture(click(button));
  const request = busy.track(new Promise(resolve => { finish = resolve; }));
  assert.equal(button.getAttribute('aria-busy'), 'true');
  const second = click(button);
  busy.capture(second);
  assert.ok(second.stopped);
  finish();
  await request;
  assert.equal(button.getAttribute('aria-busy'), null);
});

test('requests made after the click was handled mark nothing', () => {
  const timers = [];
  const busy = createBusyTracker({ schedule: callback => timers.push(callback) });
  const button = control();
  busy.capture(click(button));
  timers.forEach(run => run());
  busy.track(Promise.resolve());
  assert.equal(button.getAttribute('aria-busy'), null);
});

test('only the newest refresh replaces the page content', async () => {
  const swapped = [];
  const main = { contains: () => false, replaceWith: next => swapped.push(next.name) };
  const doc = { querySelector: () => main, activeElement: null, body: {} };
  const pages = [];
  const refresh = createPageRefresher({
    doc,
    fetchPage: () => new Promise(resolve => pages.push(resolve)),
    parse: name => ({ querySelector: () => ({ name }) })
  });
  const older = refresh(), newer = refresh();
  pages[1]('new');
  await newer;
  pages[0]('old');
  await older;
  assert.deepEqual(swapped, ['new']);
});

test('destinations that would change nothing or nest a folder in itself are refused', () => {
  const base = { bucket: 'a', sourceBucket: 'a', sourcePrefix: 'docs/', keys: ['docs/old/'] };
  assert.match(destinationProblem({ ...base, path: '/docs/' }), /already/);
  assert.match(destinationProblem({ ...base, path: 'docs/old/deeper' }), /into itself/);
  assert.equal(destinationProblem({ ...base, path: 'docs/older' }), null);
  assert.equal(destinationProblem({ ...base, bucket: 'b', path: 'docs' }), null);
  assert.equal(asPrefix(' //x// y/ '), 'x/y/');
  assert.deepEqual(folderCrumbs('a/b').map(crumb => crumb.path), ['a', 'a/b']);
});

test('a bucket is deleted only after its exact name is typed', () => {
  assert.ok(nameMatches(' media ', 'media'));
  assert.ok(!nameMatches('Media', 'media'));
  assert.ok(!nameMatches('', ''));
});
