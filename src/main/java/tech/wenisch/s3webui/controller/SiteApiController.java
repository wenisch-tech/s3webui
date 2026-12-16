// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tech.wenisch.s3webui.entity.SiteAccess;
import tech.wenisch.s3webui.entity.SiteGrant;
import tech.wenisch.s3webui.entity.WebSite;
import tech.wenisch.s3webui.service.S3ConnectionSettingsService;
import tech.wenisch.s3webui.service.SiteService;
import tech.wenisch.s3webui.service.SiteService.SiteOptions;

import java.time.Instant;
import java.util.List;

/** Manages hosted sites. A new site is read with the key the session is using. */
@RestController
@RequestMapping("/api/sites")
@RequiredArgsConstructor
public class SiteApiController {

    private final SiteService siteService;
    private final S3ConnectionSettingsService connections;

    @GetMapping
    public List<SiteView> list(Authentication authentication) {
        return siteService.list(authentication).stream().map(site -> view(authentication, site)).toList();
    }

    @PostMapping
    public SiteView publish(@RequestBody SiteRequest request, Authentication authentication) {
        return view(authentication, siteService.publish(authentication, connections.getActiveCredentialId(),
                request.bucket(), request.prefix(), request.options()));
    }

    @PutMapping("/{id}")
    public SiteView update(@PathVariable String id, @RequestBody SiteRequest request, Authentication authentication) {
        return view(authentication, siteService.update(authentication, id, request.options()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> unpublish(@PathVariable String id, Authentication authentication) {
        siteService.unpublish(authentication, id);
        return ResponseEntity.noContent().build();
    }

    private SiteView view(Authentication authentication, WebSite site) {
        boolean editable = siteService.mayEdit(authentication, site);
        // Who else may open a site is the business of those who manage it.
        return new SiteView(site.getId(), site.getName(), site.getBucket(), site.getPrefix(), site.getCredentialName(),
                site.getIndexDocument(), site.getErrorDocument(), site.effectiveAccess(),
                editable ? List.copyOf(site.getGrants()) : List.of(), site.getOwnerName(), site.getCreatedAt(),
                editable, siteService.mayRemove(authentication, site));
    }

    public record SiteRequest(String name, String bucket, String prefix, String indexDocument, String errorDocument,
                              SiteAccess access, List<SiteGrant> grants) {

        SiteOptions options() {
            return new SiteOptions(name, indexDocument, errorDocument, access, grants);
        }
    }

    public record SiteView(String id, String name, String bucket, String prefix, String credentialName,
                           String indexDocument, String errorDocument, SiteAccess access, List<SiteGrant> grants,
                           String ownerName, Instant createdAt, boolean editable, boolean removable) {
    }
}
