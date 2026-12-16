---
sidebar_label: Internal API
---

# Internal browser API (reference)

S3 Web UI's browser interface uses JSON endpoints under `/api`. They require the same authenticated browser session and CSRF protections as the UI. They are an implementation surface for the bundled UI, not a versioned public integration API; endpoint shapes may change between releases.

Use an S3 SDK or the storage provider's API for programmatic object-storage integrations. Use this page to understand browser/network behavior or to troubleshoot the bundled UI.

## Endpoint groups

| Prefix | Purpose |
|---|---|
| `/api/s3/session` | List/select the session's S3 key, submit own credentials, and conditionally reveal an assigned key. |
| `/api/buckets` | Create/list/delete buckets; list, search, upload, download, image and PDF preview (`GET /api/buckets/{bucket}/objects/preview?key=`), partial reads (`GET /api/buckets/{bucket}/objects/range?key=`), rename, copy, move, delete objects; bucket statistics, policies, CORS, versioning and retention, and multipart upload lifecycle. |
| `/api/migrations` | Start, list, cancel and dismiss server-side migrations to another S3 key, and browse the target key's buckets and folders. The source is the session's current key. |
| `/api/search` | Global search over the selected key's accessible buckets. |
| `/api/sites` | List, publish, change and unpublish [hosted sites](../Usage/Hosted-Sites.md). Hosting needs the permission; the files are read with the session's current stored key. The sites themselves are public under `/sites/{name}/`. |
| `/api/history` | Audit entries visible to the signed-in identity. |
| `/api/admin` | Administrator-only stored credentials, local users, and runtime options. |
| `/api/admin/iam` | Administrator-only storage-backend IAM capability, identity, key, group, membership, and policy operations. |

## Migrations

`POST /api/migrations` starts a copy and answers `202 Accepted` with the job. Send `sourceBucket`, `sourcePrefix`, `keys` (empty for everything below the prefix; folders end in `/`), `targetCredentialId`, `targetBucket`, `targetPrefix`, `conflictPolicy` (`SKIP`, `OVERWRITE` or `NEWER_ONLY`) and `deleteSource`. See [Migrate data between S3 keys](../Usage/Migration.md) for how the feature behaves. Poll `GET /api/migrations/{id}` (or the list at `GET /api/migrations`) for `status`, the object and byte counters and the most recent errors. `POST /api/migrations/{id}/cancel` stops a job and `DELETE /api/migrations/{id}` removes a finished one. Users see only their own jobs; administrators see all.

## Partial reads

`GET /api/buckets/{bucket}/objects/range?key=` returns part of an object; the [Parquet inspection](../Usage/User-Guide.md#inspect-parquet-files) uses it. Send exactly one `Range` header (`bytes=0-99`, `bytes=100-` or `bytes=-100` for the last 100 bytes). The answer is `206 Partial Content` with `Content-Range` and `ETag`. Send that value back as `If-Match` to make sure later reads come from the same version of the object.

| Status | Meaning |
|---|---|
| `412` | The object changed since the `If-Match` value was read. |
| `416` | The `Range` header is missing or invalid, asks for several ranges, or starts beyond the end of the object. |
| `502` | The storage service ignored the range. |

## Browser requirements

State-changing requests carry the CSRF token provided to the browser session. A direct client must also authenticate, retain the session cookie, and send the required CSRF token. Responses use normal HTTP status codes; API errors are returned as JSON by the application's exception handling.

The active S3 key is stored in the server-side HTTP session. Selecting a different key invalidates the global-search catalogue for that session. Configuration and IAM access are authorized again on the server; a client cannot gain access merely by sending another key identifier.

## Multipart uploads

For files over 5 MB, the UI initiates an upload, sends 5 MB parts to the application, completes the multipart upload, and can abort it if required. Parts are intentionally proxied through S3 Web UI; they are not browser-to-S3 presigned uploads. See [Storage workflows](../Usage/Storage-Workflows.md#upload-files).

## Operational guidance

- Do not expose `/api` as an unauthenticated public service.
- Do not build a durable external integration against undocumented endpoint payloads.
- Prefer the S3 API for object reads/writes and the identity provider/storage backend APIs for external administration.
- Use the UI's audit history and application logs to diagnose failed requests.
