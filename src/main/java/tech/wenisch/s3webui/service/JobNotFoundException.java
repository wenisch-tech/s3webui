// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

/** A migration job does not exist, or belongs to someone else. */
public class JobNotFoundException extends RuntimeException {

    public JobNotFoundException(String id) {
        super("Migration " + id + " was not found");
    }
}
