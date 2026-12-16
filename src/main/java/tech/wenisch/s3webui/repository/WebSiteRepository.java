// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import tech.wenisch.s3webui.entity.WebSite;

import java.util.List;
import java.util.Optional;

public interface WebSiteRepository extends JpaRepository<WebSite, String> {

    List<WebSite> findAllByOrderByCreatedAtDesc();

    Optional<WebSite> findByName(String name);
}
