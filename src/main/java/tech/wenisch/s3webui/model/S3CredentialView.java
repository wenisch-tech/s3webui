// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.model;

/**
 * A key as offered to a user in the picker and the navbar switcher.
 */
public record S3CredentialView(
        String id,
        String name,
        String endpointUrl,
        String region,
        boolean builtIn,
        boolean allowReveal
) {
}
