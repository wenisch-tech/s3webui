// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.model;

import lombok.Data;

import java.util.List;

@Data
public class MoveObjectsRequest {
    /** Object keys; keys ending in "/" are folders and are moved recursively. */
    private List<String> keys;
    private String targetBucket;
    private String targetPrefix;
    /** When true the sources are kept (copy); otherwise they are deleted after copying (move). */
    private boolean copy;
}
