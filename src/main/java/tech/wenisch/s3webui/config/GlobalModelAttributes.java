// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.info.BuildProperties;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import jakarta.servlet.http.HttpServletRequest;
import tech.wenisch.s3webui.model.S3CredentialView;
import tech.wenisch.s3webui.service.S3ConnectionSettingsService;
import tech.wenisch.s3webui.service.SiteService;

import java.util.List;
import java.util.Optional;

@ControllerAdvice
public class GlobalModelAttributes {

    private static final String RELEASE_PAGE_URL = "https://github.com/wenisch-tech/s3webui/releases";
    private static final String LICENSE_PAGE_URL = "https://github.com/wenisch-tech/s3webui/blob/main/LICENSE";

    private final BuildProperties buildProperties;
    private final S3ConnectionSettingsService s3ConnectionSettingsService;
    private final OidcProperties oidcProperties;
    private final AuthenticationProperties authenticationProperties;

    @Autowired
    public GlobalModelAttributes(
            ObjectProvider<BuildProperties> buildPropertiesProvider,
            S3ConnectionSettingsService s3ConnectionSettingsService,
            OidcProperties oidcProperties,
            AuthenticationProperties authenticationProperties) {
        this.buildProperties = buildPropertiesProvider.getIfAvailable();
        this.s3ConnectionSettingsService = s3ConnectionSettingsService;
        this.oidcProperties = oidcProperties;
        this.authenticationProperties = authenticationProperties;
    }

    private SiteService siteService;

    @Autowired
    void setSiteService(SiteService siteService) {
        this.siteService = siteService;
    }

    /** Whether the bucket page offers to host a site. */
    @ModelAttribute("canPublishSites")
    public boolean canPublishSites(Authentication authentication) {
        return siteService != null && siteService.canPublish(authentication);
    }

    /** Visitors' requests are served with the key, so it has to be a stored one. */
    @ModelAttribute("hostingNeedsStoredKey")
    public boolean hostingNeedsStoredKey(Authentication authentication) {
        return isSignedIn(authentication) && s3ConnectionSettingsService.getActiveCredentialId() == null;
    }

    @ModelAttribute("showHostedSites")
    public boolean showHostedSites(Authentication authentication) {
        return siteService != null && siteService.showsList(authentication);
    }

    @ModelAttribute("oidcEnabled")
    public boolean oidcEnabled() {
        return !authenticationProperties.isDisabled() && oidcProperties.isEnabled();
    }

    @ModelAttribute("authenticationDisabled")
    public boolean authenticationDisabled() {
        return authenticationProperties.isDisabled();
    }

    @ModelAttribute("oidcRequiredRole")
    public String oidcRequiredRole() {
        return oidcProperties.getRequiredRole();
    }

    @ModelAttribute("oidcProviders")
    public List<OidcProperties.LoginProviderView> oidcProviders() {
        return oidcProperties.getLoginProviders();
    }

    @ModelAttribute("isAdmin")
    public boolean isAdmin(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch("ROLE_ADMIN"::equals);
    }

    /** The key the current session browses with, for the navbar switcher. */
    @ModelAttribute("activeCredentialName")
    public String activeCredentialName(Authentication authentication) {
        return isSignedIn(authentication) ? s3ConnectionSettingsService.getActiveCredentialName() : null;
    }

    @ModelAttribute("availableCredentials")
    public List<S3CredentialView> availableCredentials(Authentication authentication) {
        return isSignedIn(authentication) ? s3ConnectionSettingsService.listAvailableCredentials() : List.of();
    }

    @ModelAttribute("basePath")
    public String basePath(HttpServletRequest request) {
        return request.getContextPath();
    }

    @ModelAttribute("appVersion")
    public String appVersion() {
        return Optional.ofNullable(buildProperties)
                .map(BuildProperties::getVersion)
                .orElse("dev");
    }

    @ModelAttribute("releasePageUrl")
    public String releasePageUrl() {
        return RELEASE_PAGE_URL;
    }

    @ModelAttribute("licensePageUrl")
    public String licensePageUrl() {
        return LICENSE_PAGE_URL;
    }

    @ModelAttribute("s3BreadcrumbLabel")
    public String s3BreadcrumbLabel(Authentication authentication) {
        String name = activeCredentialName(authentication);
        return name == null || name.isBlank() ? "S3" : name;
    }

    private boolean isSignedIn(Authentication authentication) {
        return authentication != null
                && authentication.isAuthenticated()
                && !"anonymousUser".equals(authentication.getName());
    }
}
