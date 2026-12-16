// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import tech.wenisch.s3webui.entity.AppUser;
import tech.wenisch.s3webui.entity.GrantType;
import tech.wenisch.s3webui.entity.SiteAccess;
import tech.wenisch.s3webui.entity.SiteGrant;
import tech.wenisch.s3webui.entity.WebSite;
import tech.wenisch.s3webui.model.ResolvedCredential;
import tech.wenisch.s3webui.model.S3CredentialView;
import tech.wenisch.s3webui.repository.AppUserRepository;
import tech.wenisch.s3webui.repository.WebSiteRepository;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SiteServiceTest {

    private final WebSiteRepository sites = mock(WebSiteRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final S3CredentialAccessService credentials = mock(S3CredentialAccessService.class);
    private final AppSettingsService settings = mock(AppSettingsService.class);
    private final SiteService service =
            new SiteService(sites, users, credentials, mock(AuditHistoryService.class), settings);

    private final Authentication admin = new TestingAuthenticationToken("admin@example.com", "x", "ROLE_ADMIN");
    private final Authentication user = new TestingAuthenticationToken("user@example.com", "x", "ROLE_USER");

    private void account(boolean enabled, Boolean permission) {
        when(users.findByEmailIgnoreCase("user@example.com")).thenReturn(Optional.of(AppUser.builder()
                .email("user@example.com").enabled(enabled).canPublishSites(permission).build()));
    }

    @Test
    void administratorsAndGrantedUsersMayPublish() {
        assertThat(service.canPublish(admin)).isTrue();
        assertThat(service.canPublish(user)).isFalse();
        account(true, null);
        assertThat(service.canPublish(user)).isFalse();
        account(true, true);
        assertThat(service.canPublish(user)).isTrue();
        account(false, true);
        assertThat(service.canPublish(user)).isFalse();
    }

    @Test
    void publishingWithoutPermissionSavesNothing() {
        assertThatThrownBy(() -> service.publish(user, "env", "b", "", options("demo", null, null)))
                .isInstanceOf(AccessDeniedException.class);
        verify(sites, never()).save(any());
    }

    @Test
    void needsAStoredKey() {
        assertThatThrownBy(() -> service.publish(admin, null, "b", "", options("demo", null, null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("stored");
    }

    @Test
    void storesTheFolderAndDefaultsTheIndexPage() {
        when(credentials.resolve(admin, "env"))
                .thenReturn(new ResolvedCredential("env", "Default", "a", "s", "", "us-east-1", false));
        when(sites.save(any())).thenAnswer(call -> call.getArgument(0));

        WebSite site = service.publish(admin, "env", "b", "web/out", options("demo", " ", "/404.html"));

        assertThat(site.getPrefix()).isEqualTo("web/out/");
        assertThat(site.getIndexDocument()).isEqualTo("index.html");
        assertThat(site.getErrorDocument()).isEqualTo("404.html");
        assertThatThrownBy(() -> service.publish(admin, "env", "b", "", options("demo", "a/b.html", null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.publish(admin, "env", "b", "", options("demo", null, "../x")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void usersCannotRemoveOthersSites() {
        when(sites.findById("1")).thenReturn(Optional.of(WebSite.builder().id("1").ownerName("other@example.com").build()));

        assertThatThrownBy(() -> service.unpublish(user, "1")).isInstanceOf(SiteNotFoundException.class);
        verify(sites, never()).delete(any());
    }

    @Test
    void acceptsOnlyPlainAndUnusedNames() {
        for (String name : new String[] {null, "", "a b", "a/b", "..", "a.b", "-a", "a-", "\u00e4", "a".repeat(64)}) {
            assertThatThrownBy(() -> service.publish(admin, "env", "b", "", options(name, null, null)))
                    .as(name).isInstanceOf(IllegalArgumentException.class);
        }
        when(sites.findByName("taken")).thenReturn(Optional.of(new WebSite()));
        assertThatThrownBy(() -> service.publish(admin, "env", "b", "", options(" Taken ", null, null)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("already in use");
        verify(sites, never()).save(any());
    }

    @Test
    void showsSitesAccordingToPermissionAccessAndSettings() {
        WebSite reachable = WebSite.builder().id("1").credentialId("1").ownerName("other@example.com").build();
        WebSite hidden = WebSite.builder().id("2").credentialId("2").ownerName("other@example.com").build();
        when(sites.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(reachable, hidden));
        when(credentials.listAccessible(user))
                .thenReturn(List.of(new S3CredentialView("1", "mine", "", "", false, false)));
        account(true, false);

        assertThat(service.list(admin)).containsExactly(reachable, hidden);
        assertThat(service.list(user)).isEmpty();
        assertThat(service.showsList(user)).isFalse();

        when(settings.areSitesShownToUsersWithAccess()).thenReturn(true);
        assertThat(service.list(user)).containsExactly(reachable);
        assertThat(service.showsList(user)).isTrue();

        when(settings.areSitesShownToUsersWithAccess()).thenReturn(false);
        account(true, true);
        assertThat(service.list(user)).containsExactly(reachable);

        when(settings.areAllSitesShownToAllUsers()).thenReturn(true);
        account(true, false);
        assertThat(service.list(user)).containsExactly(reachable, hidden);
        assertThat(service.mayRemove(user, hidden)).isFalse();
        assertThat(service.mayEdit(user, hidden)).isFalse();
    }

    @Test
    void opensSitesForThoseTheAccessNames() {
        WebSite site = WebSite.builder().id("1").ownerName("owner@example.com").build();
        Authentication member = new TestingAuthenticationToken("m@example.com", "x", "ROLE_USER", "GROUP_team");

        assertThat(service.mayView(null, site)).isTrue();

        site.setAccess(SiteAccess.AUTHENTICATED);
        assertThat(service.mayView(null, site)).isFalse();
        assertThat(service.mayView(user, site)).isTrue();

        site.setAccess(SiteAccess.RESTRICTED);
        assertThat(service.mayView(user, site)).isFalse();
        assertThat(service.mayView(admin, site)).isTrue();
        for (SiteGrant grant : new SiteGrant[] {new SiteGrant(GrantType.USER, "M@example.com"),
                new SiteGrant(GrantType.GROUP, "/team"), new SiteGrant(GrantType.ROLE, "USER")}) {
            site.setGrants(List.of(grant));
            assertThat(service.mayView(member, site)).as(grant.toString()).isTrue();
        }
        site.setGrants(List.of(new SiteGrant(GrantType.GROUP, "others")));
        assertThat(service.mayView(member, site)).isFalse();
    }

    private static SiteService.SiteOptions options(String name, String index, String error) {
        return new SiteService.SiteOptions(name, index, error, null, null);
    }
}
