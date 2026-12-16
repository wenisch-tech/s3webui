// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** A certificate an administrator added to the trust the application uses for outbound TLS. */
@Entity
@Table(name = "trusted_certificate")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TrustedCertificate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String name;

    @Column(columnDefinition = "text", nullable = false)
    private String pem;

    /** SHA-256 of the DER encoding, as colon separated hex. */
    @Column(length = 95, nullable = false, unique = true)
    private String fingerprint;

    @Column(length = 1024)
    private String subject;

    @Column(length = 1024)
    private String issuer;

    private Instant notBefore;

    private Instant notAfter;

    private String addedBy;

    private Instant addedAt;
}
