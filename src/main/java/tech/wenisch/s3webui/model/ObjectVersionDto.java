// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.model;

import java.time.Instant;

public record ObjectVersionDto(
        String versionId,
        boolean latest,
        boolean deleteMarker,
        long size,
        Instant lastModified,
        String storageClass) {
}
