// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.model;

import lombok.Data;

import java.util.List;

@Data
public class CompleteMultipartRequest {
    private String uploadId;
    private String key;
    private List<PartETag> parts;

    @Data
    public static class PartETag {
        private int partNumber;
        private String eTag;
    }
}
