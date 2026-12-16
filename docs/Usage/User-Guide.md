---
sidebar_label: Interface overview
---

# Get around the interface

This is a short orientation for day-to-day work. For step-by-step object operations, see [Storage workflows](Storage-Workflows.md); for security-sensitive bucket settings, see [Bucket policies and CORS](Bucket-Configuration.md).

## Select an S3 key

The key button in the top bar shows the storage connection for the current browser session. Select it to switch to another stored key you have been granted, or to connect with your own credentials when the administrator permits it. Changing the key changes the buckets and objects you can see; it does not sign you out.

## Browse and search

- **Buckets** displays the buckets reachable with the active key. Switch between grid, table, and chart views; sort, create, or delete buckets. The **…** menu on each card or list row opens the bucket's settings.
- Open a bucket to navigate its prefixes with breadcrumbs. Object rows can be sorted by name, size, and last-modified time.
- The search field in a bucket filters the current path as you type. Enable **Search subfolders** when the desired item may be below the current prefix.
- The global search control searches every bucket available to the active key. It shows top suggestions and a paginated result page. Its per-session catalogue is cached for five minutes; use refresh when you need a new listing immediately.

## Use the keyboard

On the bucket overview and inside a bucket you can move through the list without a mouse.

| Key | Does |
|---|---|
| **↓** / **↑** | Moves to the next or previous bucket, folder or file. With nothing focused, goes to the first one. |
| **←** / **→** | Moves sideways in card view. |
| **Home** / **End** | Goes to the first or last item on the page. |
| **Enter** | Opens the bucket or folder. On a file that can be previewed or inspected, opens it. |
| **Backspace** | Goes back up: to the parent folder, or from a bucket to the bucket overview. |
| **Tab** | Reaches the other controls of the item, such as its checkbox and actions. |

In the bucket's search field, **↓** jumps to the first result. While you type in a search field or a dialog is open, the other keys keep their usual meaning.

## Upload, download, and organise

Select **Upload** in a bucket to add files. In the dialog, **browse** picks files and **browse folder** picks a whole folder; both can also be dragged in. Up to four files are uploaded at a time. Large files continue as multipart uploads through S3 Web UI. The dialog shows the progress of each file and of the whole batch.

Use the object row controls to download or rename an object. Select multiple objects to copy, move, or delete them. Moving and renaming create keys at the destination; do not interrupt the operation or assume an object is atomic across different S3 providers.

To copy or move data to a different S3 key, use **Migrate** from the bucket menu or **Migrate selected** in a bucket. It runs on the server and reports progress in a widget in the bottom-right corner; see [Migrate data between S3 keys](Migration.md).

Use **New folder** to create a virtual prefix. Removing a folder means deleting its contents; S3 does not have physical folders.

## Drag and drop

Drag files from your computer into the browser window. A frame and a hint show where they will go, and the bucket or folder under the pointer is highlighted:

- On the dashboard, drop onto a bucket card or list row.
- Inside a bucket, drop onto a folder, or anywhere else to use the current folder.

The upload dialog then opens with the files listed; select **Upload** to start.

### Folders

A folder you drop or choose keeps its structure: `photos/2026/a.jpg` arrives under that path below the destination. Empty folders are not created, and `.DS_Store` and `Thumbs.db` files inside folders are left out. One upload takes at most 10,000 files. Files that already exist at the destination are overwritten without a warning.

## Image previews

JPEG, PNG, GIF, WebP, BMP and AVIF files show a thumbnail in the object listing. Hover over the thumbnail or the file name for a larger preview, and click the thumbnail, the file name or the preview button (eye) for the full view. Other files, including SVG, behave as before.

Use the **List view** and **Card view** buttons next to the search box to switch layouts. Cards show a large picture area for each file; sorting, search, selection and file actions work the same, and the browser remembers your choice.

Thumbnails and hover previews load the whole image from S3, so they are limited to files up to 5 MB (`THUMBNAIL_MAX_SIZE_MB`). Larger images can still be opened with the preview button. Administrators can switch thumbnails and hover previews off with **Show image thumbnails** under **Settings → Options**; this reduces S3 requests and traffic while browsing.

## Preview text and PDF files

Select the preview button (eye) or the file name to look into a file without downloading it.

- **Text files** (`.txt`, `.log`, `.json`, `.ndjson`, `.csv`, `.tsv`, `.yaml`, `.yml`, `.xml`, `.md`, `.ini`, `.conf`, `.properties`, `.toml`, `.sql`, `.sh`, `.py`, `.js`, `.ts`, `.java`, `.html`, `.css`, `.env`): the first 1 MB is read and shown as UTF-8 text. HTML and Markdown are shown as source.
- **JSON** files up to that size are indented.
- **CSV and TSV** are shown as a table of up to 500 rows, with the first row as headings. **Show raw text** switches to the text. The separator of a CSV file is detected: comma, semicolon, tab or `|`.
- **PDF** files open in the PDF viewer of your browser. Where there is none, as expected in the desktop app, download the file instead.

## Inspect Parquet files

You can look into a `.parquet` file without downloading it. Select the **Inspect** button (table icon) in its row, or click the file name. The dialog has three tabs:

| Tab | Shows |
|---|---|
| **Data** | 50 rows per page, with **Previous** and **Next**. Open **Columns** to choose what is shown; the first 20 columns are selected at the start. |
| **Schema & statistics** | Each column with its type and whether it is optional, plus the minimum, maximum and number of nulls recorded in the file. |
| **File info** | Number of rows and row groups, file size, compression, the program that wrote the file and its key/value metadata. |

Only the parts of the file that are needed are read from S3, so large files open without being transferred as a whole. How much one page needs depends on the size of the file's row groups and on the selected columns. If it could be more than 50 MB, you are asked before it is loaded; select fewer columns to reduce it.

Things to know:

- Uncompressed, Snappy, Gzip, Zstd, Brotli and LZ4 files can be read. Encrypted Parquet files are not supported.
- Statistics come from the file and are not recalculated. A value shows as **not recorded** if the writer left it out, and writers may shorten the minimum and maximum of long text.
- Timestamps are shown in UTC, to the millisecond.
- If the file is overwritten while it is open, loading stops with a message. Close the dialog and open it again.
- The dialog only reads. It has no filtering, sorting or export; download the file for that.

## Bucket settings

Within a bucket, administrators and users with the underlying S3 permissions can open:

- **Policy** to read, edit, or remove the bucket IAM policy. The editor validates JSON before it is sent to the storage service.
- **CORS** to manage browser-origin rules in the `aws s3api` JSON shape. This configures the bucket, not S3 Web UI itself.
- **Delete bucket** to remove a bucket after you type its name. A non-empty bucket also needs **Also delete all files in it**.

Treat a bucket policy and a CORS rule as production security settings. Test changes against a non-production bucket first, especially wildcard origins or broad policy principals.

For JSON examples and troubleshooting, see [Bucket policies and CORS](Bucket-Configuration.md).

## History

**History** shows activity performed through S3 Web UI, including uploads, deletes, renames, copies, moves, and IAM changes. Downloads and other reads are not recorded. Filter the table by user or action to investigate a workflow.

![The History page lists newest actions first and can filter by user and action](../.img/history.png)

The history is an application audit trail, not an exhaustive S3 server audit log. Actions performed outside S3 Web UI are not added to it.

For audit visibility and retention, see [Audit history](Audit-History.md).

## Theme and access messages

Use the sun/moon button to choose light or dark appearance. The preference is saved in the browser's local storage. If a previously available key disappears or a request is denied, ask an administrator to verify the key grant and the permissions supplied by the underlying S3 credential.
