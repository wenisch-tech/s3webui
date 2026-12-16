// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.entity;

/** Who may open a hosted site. */
public enum SiteAccess {

    /** Anyone with the address, without signing in. */
    PUBLIC,

    /** Everyone who can sign in to the application. */
    AUTHENTICATED,

    /** The users, roles and groups named in the site's grants, besides its publisher and administrators. */
    RESTRICTED
}
