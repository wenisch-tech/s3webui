// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

public class DuplicateBucketException extends RuntimeException {

    public DuplicateBucketException(String message) {
        super(message);
    }
}
