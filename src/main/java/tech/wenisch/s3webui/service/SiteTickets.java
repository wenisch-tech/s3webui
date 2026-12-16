// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tech.wenisch.s3webui.entity.SiteGrant;
import tech.wenisch.s3webui.entity.WebSite;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.stream.Collectors;

/**
 * The short-lived pass in the address of a protected site. The sandbox keeps the session cookie away
 * from a site's scripts, styles and images, so relative links carry the pass instead.
 *
 * <p>It stands for one site and its current access rules: changing those voids every pass.
 */
@Service
public class SiteTickets {

    static final Duration LIFETIME = Duration.ofHours(1);

    private final byte[] key;
    private final Clock clock;

    @Autowired
    public SiteTickets(CryptoService crypto) {
        this(crypto.deriveKey("hosted-site-tickets"), Clock.systemUTC());
    }

    SiteTickets(byte[] key, Clock clock) {
        this.key = key;
        this.clock = clock;
    }

    /** A path segment: {@code ~expiry.signature}. */
    public String issue(WebSite site) {
        long expires = clock.instant().plus(LIFETIME).getEpochSecond();
        return "~" + expires + "." + sign(site, expires);
    }

    public boolean isValid(WebSite site, String ticket) {
        int dot = ticket.indexOf('.');
        if (!ticket.startsWith("~") || dot < 0) {
            return false;
        }
        try {
            long expires = Long.parseLong(ticket.substring(1, dot));
            return expires > clock.instant().getEpochSecond() && MessageDigest.isEqual(
                    sign(site, expires).getBytes(StandardCharsets.US_ASCII),
                    ticket.substring(dot + 1).getBytes(StandardCharsets.UTF_8));
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private String sign(WebSite site, long expires) {
        String rules = site.effectiveAccess() + site.getGrants().stream()
                .map(SiteGrant::toString)
                .sorted()
                .collect(Collectors.joining());
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(
                    (site.getId() + "\n" + expires + "\n" + rules).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to sign a site pass", e);
        }
    }
}
