// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.stereotype.Service;
import tech.wenisch.s3webui.entity.AppUser;
import tech.wenisch.s3webui.entity.GrantType;
import tech.wenisch.s3webui.entity.SiteAccess;
import tech.wenisch.s3webui.entity.SiteGrant;
import tech.wenisch.s3webui.entity.WebSite;
import tech.wenisch.s3webui.model.ResolvedCredential;
import tech.wenisch.s3webui.model.S3CredentialView;
import tech.wenisch.s3webui.repository.AppUserRepository;
import tech.wenisch.s3webui.repository.WebSiteRepository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Who may host sites, who sees them, and what is hosted. */
@Service
@RequiredArgsConstructor
public class SiteService {

    private final WebSiteRepository sites;
    private final AppUserRepository users;
    private final S3CredentialAccessService credentials;
    private final AuditHistoryService audit;
    private final AppSettingsService settings;

    private static final Pattern NAME = Pattern.compile("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?");

    /** Administrators always may; others need the permission, read from the database so removal is immediate. */
    public boolean canPublish(Authentication authentication) {
        if (!isSignedIn(authentication)) {
            return false;
        }
        return isAdmin(authentication) || users.findByEmailIgnoreCase(nameOf(authentication))
                .filter(AppUser::isEnabled)
                .map(user -> Boolean.TRUE.equals(user.getCanPublishSites()))
                .orElse(false);
    }

    /** What the publisher chooses; access null means public. */
    public record SiteOptions(String name, String indexDocument, String errorDocument, SiteAccess access,
                              List<SiteGrant> grants) {
    }

    public WebSite publish(Authentication authentication, String credentialId, String bucket, String prefix,
                           SiteOptions options) {
        requirePermission(authentication);
        if (credentialId == null || credentialId.isBlank()) {
            throw new IllegalArgumentException(
                    "A hosted site needs a stored S3 key. Pick a stored key instead of your own credentials.");
        }
        if (bucket == null || bucket.isBlank()) {
            throw new IllegalArgumentException("A bucket is required");
        }
        WebSite site = WebSite.builder()
                .id(UUID.randomUUID().toString())
                .bucket(bucket.trim())
                .prefix(MigrationService.folderPrefix(prefix, true))
                .ownerName(nameOf(authentication))
                .createdAt(Instant.now())
                .build();
        apply(site, options);
        ResolvedCredential credential = credentials.resolve(authentication, credentialId);
        site.setCredentialId(credential.id());
        site.setCredentialName(credential.name());
        site = save(site);
        record(authentication, "PUBLISH", site, "Hosted at " + describe(site));
        return site;
    }

    public WebSite update(Authentication authentication, String id, SiteOptions options) {
        requirePermission(authentication);
        WebSite site = requireOwn(authentication, id);
        apply(site, options);
        site = save(site);
        record(authentication, "EDIT", site, "Changed hosted site " + describe(site));
        return site;
    }

    /** Whether this user may open the site. */
    public boolean mayView(Authentication authentication, WebSite site) {
        if (site.effectiveAccess() == SiteAccess.PUBLIC) {
            return true;
        }
        if (!isSignedIn(authentication)) {
            return false;
        }
        return site.effectiveAccess() == SiteAccess.AUTHENTICATED
                || mayRemove(authentication, site)
                || site.getGrants().stream().anyMatch(grant -> S3CredentialAccessService.matches(
                        authentication, grant.getGrantType(), grant.getGrantValue()));
    }

    /** Checks everything before changing anything, so that a refused change leaves the site as it was. */
    private void apply(WebSite site, SiteOptions options) {
        String name = siteName(options.name());
        if (!name.equals(site.getName())) {
            requireFree(name);
        }
        String index = indexDocument(options.indexDocument());
        String error = errorDocument(options.errorDocument());
        SiteAccess access = options.access() == null ? SiteAccess.PUBLIC : options.access();
        List<SiteGrant> grants = access == SiteAccess.RESTRICTED ? grants(options.grants()) : List.of();
        site.setName(name);
        site.setIndexDocument(index);
        site.setErrorDocument(error);
        site.setAccess(access);
        site.setGrants(new ArrayList<>(grants));
    }

    private static List<SiteGrant> grants(List<SiteGrant> requested) {
        if (requested == null) {
            return List.of();
        }
        return requested.stream().map(grant -> {
            String value = grant.getGrantValue() == null ? "" : grant.getGrantValue().trim();
            if (grant.getGrantType() == null || grant.getGrantType() == GrantType.ALL_AUTHENTICATED
                    || value.isEmpty()) {
                throw new IllegalArgumentException("Each entry needs a user, role or group");
            }
            return new SiteGrant(grant.getGrantType(), value);
        }).distinct().toList();
    }

    private static String describe(WebSite site) {
        return "/sites/" + site.getName() + "/ ("
                + site.effectiveAccess().name().toLowerCase(Locale.ROOT) + ")";
    }

    /** Taking a site offline needs no permission, only ownership: it can only make less public. */
    public void unpublish(Authentication authentication, String id) {
        WebSite site = requireOwn(authentication, id);
        sites.delete(site);
        record(authentication, "UNPUBLISH", site, "Removed hosted site " + describe(site));
    }

    /**
     * The sites a user is shown. Administrators see all; others see those hosted with a key they may use,
     * if they can publish or the administrator shows sites to everyone with access.
     */
    public List<WebSite> list(Authentication authentication) {
        if (!isSignedIn(authentication)) {
            return List.of();
        }
        if (isAdmin(authentication) || settings.areAllSitesShownToAllUsers()) {
            return sites.findAllByOrderByCreatedAtDesc();
        }
        if (!canPublish(authentication) && !settings.areSitesShownToUsersWithAccess()) {
            return List.of();
        }
        Set<String> accessible = credentials.listAccessible(authentication).stream()
                .map(S3CredentialView::id)
                .collect(Collectors.toSet());
        return sites.findAllByOrderByCreatedAtDesc().stream()
                .filter(site -> accessible.contains(site.getCredentialId()))
                .toList();
    }

    /** Whether the navigation offers the list of hosted sites. */
    public boolean showsList(Authentication authentication) {
        if (!isSignedIn(authentication)) {
            return false;
        }
        return canPublish(authentication) || settings.areAllSitesShownToAllUsers()
                || (settings.areSitesShownToUsersWithAccess() && !list(authentication).isEmpty());
    }

    /** Seeing a site does not allow changing it: that takes its publisher or an administrator. */
    public boolean mayRemove(Authentication authentication, WebSite site) {
        return isAdmin(authentication) || site.getOwnerName().equalsIgnoreCase(nameOf(authentication));
    }

    public boolean mayEdit(Authentication authentication, WebSite site) {
        return canPublish(authentication) && mayRemove(authentication, site);
    }

    public Optional<WebSite> find(String name) {
        return sites.findByName(name);
    }

    private WebSite requireOwn(Authentication authentication, String id) {
        return sites.findById(id)
                .filter(site -> mayRemove(authentication, site))
                .orElseThrow(SiteNotFoundException::new);
    }

    private void requireFree(String name) {
        if (sites.findByName(name).isPresent()) {
            throw nameTaken(name);
        }
    }

    private WebSite save(WebSite site) {
        try {
            return sites.save(site);
        } catch (DataIntegrityViolationException ex) {
            // Taken between the check and now.
            throw nameTaken(site.getName());
        }
    }

    private static IllegalStateException nameTaken(String name) {
        return new IllegalStateException("The name '" + name + "' is already in use. Pick another one.");
    }

    /** One URL segment that needs no encoding. */
    private static String siteName(String value) {
        String name = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException(
                    "The name may use letters a-z, digits and hyphens, up to 63 characters, "
                            + "and cannot start or end with a hyphen");
        }
        return name;
    }

    private void requirePermission(Authentication authentication) {
        if (!canPublish(authentication)) {
            throw new AccessDeniedException("You are not allowed to host sites. Ask an administrator.");
        }
    }

    private static String indexDocument(String value) {
        String name = value == null || value.isBlank() ? "index.html" : value.trim();
        if (name.contains("/") || name.equals(".") || name.equals("..")) {
            throw new IllegalArgumentException("The index page is a file name, without folders");
        }
        return name;
    }

    private static String errorDocument(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String path = value.trim().replaceFirst("^/+", "");
        if (Arrays.stream(path.split("/", -1)).anyMatch(part -> part.isEmpty() || part.equals(".") || part.equals(".."))) {
            throw new IllegalArgumentException("The error page is not a valid path");
        }
        return path;
    }

    private void record(Authentication authentication, String action, WebSite site, String details) {
        audit.record(nameOf(authentication), action, "SITE", site.getBucket(), site.getPrefix(), details);
    }

    private static boolean isSignedIn(Authentication authentication) {
        return authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }

    private static boolean isAdmin(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch("ROLE_ADMIN"::equals);
    }

    private static String nameOf(Authentication authentication) {
        String email = AuthenticationIdentity.emailOf(authentication);
        return email != null ? email : authentication.getName();
    }
}
