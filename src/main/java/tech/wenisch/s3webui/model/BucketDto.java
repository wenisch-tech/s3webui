// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.model;

import lombok.Builder;
import lombok.Data;

import java.time.Instant;

@Data
@Builder
public class BucketDto {
    private String name;
    private Instant creationDate;
}
