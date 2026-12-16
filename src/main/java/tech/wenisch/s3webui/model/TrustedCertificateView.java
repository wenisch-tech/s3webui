// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.model;

import java.time.Instant;

/**
 * A trusted certificate as the settings page lists it.
 *
 * @param id     database id; {@code null} for certificates supplied by the deployment
 * @param source {@code DEPLOYMENT} (mounted files, read-only) or {@code ADDED}
 */
public record TrustedCertificateView(
        Long id,
        String name,
        String subject,
        String issuer,
        Instant notBefore,
        Instant notAfter,
        String fingerprint,
        String source,
        boolean expired,
        boolean expiresSoon,
        String addedBy,
        Instant addedAt
) {
}
