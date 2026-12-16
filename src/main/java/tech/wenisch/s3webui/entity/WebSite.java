// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.entity;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** A bucket, or a folder in it, served as a website at {@code /sites/{name}/}. */
@Entity
@Table(name = "web_site")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WebSite {

    @Id
    @Column(length = 36)
    private String id;

    /** Chosen by the publisher: the site is at {@code /sites/{name}/}. */
    @Column(length = 63, unique = true)
    private String name;

    /** The stored key the files are read with. */
    private String credentialId;

    private String credentialName;

    private String bucket;

    /** Empty for the whole bucket, else ends in {@code /}. */
    @Column(length = 2048)
    private String prefix;

    private String indexDocument;

    /** Shown for missing files; may be null. */
    @Column(length = 2048)
    private String errorDocument;

    private String ownerName;

    /** Null means public. */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 20)
    private SiteAccess access;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "web_site_grant", joinColumns = @JoinColumn(name = "site_id"))
    @Builder.Default
    private List<SiteGrant> grants = new ArrayList<>();

    private Instant createdAt;

    public SiteAccess effectiveAccess() {
        return access == null ? SiteAccess.PUBLIC : access;
    }
}
