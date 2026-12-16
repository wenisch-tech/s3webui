// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

/** Also thrown for another user's site, so that its existence is not revealed. */
public class SiteNotFoundException extends RuntimeException {

    public SiteNotFoundException() {
        super("No such hosted site");
    }
}
