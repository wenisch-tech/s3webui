---
sidebar_label: Activity history
---

# Review the activity history

Open **History** to review actions performed through S3 Web UI. The table lists newest entries first and can be filtered by user and action.

![History filters for user and action](../.img/history.png)

## Visibility and retention

- Administrators see every audit entry.
- Other users see only entries recorded for their own application identity.
- The application retains the newest 1,000 entries and removes older entries as new actions are recorded.

Each entry includes the timestamp, user, active S3 key, action, resource type, bucket, object key where applicable, and result details. Audit history persists in the application database, so it survives a normal restart when the database is persisted.

## Recorded activity

The history records changes made through S3 Web UI. Failed audited operations record an error detail when possible.

| Action | Recorded for |
|---|---|
| `CREATE` | uploads, new folders and buckets, new IAM users, keys, groups and policies, added trusted certificates |
| `PUBLISH` / `UNPUBLISH` | a folder was published as a [hosted site](Hosted-Sites.md) or taken offline |
| `EDIT` | renames, restored versions, bucket policy, CORS, versioning and lifecycle changes, IAM changes |
| `DELETE` | deleted objects, versions, buckets and bucket settings, IAM entries and trusted certificates |
| `COPY`, `MOVE` | copying and moving objects |
| `MIGRATE` | migrations to another S3 key |

An upload of several files is one `CREATE` entry. It names the folder the files went into and counts how many were uploaded and how many failed, with the first failure. The single file names are not kept.

**Reading data is not recorded.** Downloads (including ZIP downloads), image previews and [Parquet inspection](User-Guide.md#inspect-parquet-files) leave no entry. To find out who read an object, use the access logs of your storage service. These show the S3 key that was used, not the S3 Web UI user.

It is not a storage-backend audit log. Changes made with another S3 client, the AWS console, a provider CLI, or a provider-specific administration console do not appear here.

## Investigation workflow

1. Filter by a user to see what that person did through the application.
2. Filter by an action such as `CREATE` (which includes uploads), `DELETE`, `MOVE`, or `EDIT`.
3. Check the active credential and resource fields before restoring data or changing permissions.
4. Use the storage provider's own audit trail as the source of truth for activity outside S3 Web UI.

For a destructive-operation workflow, see [Storage workflows](Storage-Workflows.md). For IAM changes, see [IAM management](../Administration/IAM-Management.md).
