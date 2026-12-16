// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

import org.junit.jupiter.api.Test;
import tech.wenisch.s3webui.entity.SiteAccess;
import tech.wenisch.s3webui.entity.WebSite;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class SiteTicketsTest {

    private final byte[] key = new byte[32];
    private final Instant now = Instant.parse("2026-01-01T00:00:00Z");

    private SiteTickets at(Instant instant) {
        return new SiteTickets(key, Clock.fixed(instant, ZoneOffset.UTC));
    }

    @Test
    void holdsForOneSiteItsRulesAndALimitedTime() {
        WebSite site = WebSite.builder().id("1").access(SiteAccess.AUTHENTICATED).build();
        String ticket = at(now).issue(site);

        assertThat(at(now).isValid(site, ticket)).isTrue();
        assertThat(at(now.plus(SiteTickets.LIFETIME)).isValid(site, ticket)).isFalse();
        assertThat(at(now).isValid(WebSite.builder().id("2").access(SiteAccess.AUTHENTICATED).build(), ticket))
                .isFalse();
        assertThat(at(now).isValid(site, ticket.replaceFirst("~\\d+", "~9999999999"))).isFalse();
        assertThat(at(now).isValid(site, "~x.y")).isFalse();

        site.setAccess(SiteAccess.RESTRICTED);
        assertThat(at(now).isValid(site, ticket)).isFalse();
    }
}
