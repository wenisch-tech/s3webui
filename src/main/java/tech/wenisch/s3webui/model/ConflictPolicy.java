// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.model;

/** What a migration does with an object that already exists at the destination. */
public enum ConflictPolicy {
    /** Leave the existing destination object untouched. */
    SKIP,
    /** Replace the destination object. */
    OVERWRITE,
    /** Replace the destination object only when the source is newer. */
    NEWER_ONLY
}
