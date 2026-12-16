// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriUtils;
import tech.wenisch.s3webui.entity.WebSite;
import tech.wenisch.s3webui.service.SiteService;
import tech.wenisch.s3webui.service.SiteTickets;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * The sign-in check in front of a protected site. It is part of the application, so signing in and the
 * session work as everywhere else; it sends the visitor on to the site with a pass in the address.
 */
@RestController
@RequiredArgsConstructor
public class SiteAccessController {

    private final SiteService siteService;
    private final SiteTickets tickets;

    @GetMapping("/site-access/{name}")
    public void enter(@PathVariable String name,
                      @RequestParam(defaultValue = "") String path,
                      @RequestParam(required = false) String query,
                      Authentication authentication,
                      HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        WebSite site = siteService.find(name).orElse(null);
        // The path arrives decoded, so encode it again before checking and using it.
        String encoded = UriUtils.encodePath(path, StandardCharsets.UTF_8);
        if (site == null || SiteController.sitePath(encoded) == null) {
            answer(response, HttpServletResponse.SC_NOT_FOUND, "Not found");
            return;
        }
        // Only for someone going there: a page that loads this as a script or image gets nothing.
        if (!SiteController.isNavigation(request) || !siteService.mayView(authentication, site)) {
            answer(response, HttpServletResponse.SC_FORBIDDEN, "You are not allowed to open this site.");
            return;
        }
        String target = request.getContextPath() + "/sites/" + site.getName() + "/" + tickets.issue(site) + "/"
                + encoded;
        if (query != null && query.chars().noneMatch(Character::isISOControl)) {
            target += "?" + query;
        }
        response.setStatus(HttpServletResponse.SC_FOUND);
        response.setHeader(HttpHeaders.LOCATION, target);
    }

    private static void answer(HttpServletResponse response, int status, String text) throws IOException {
        response.setStatus(status);
        response.setContentType("text/plain; charset=utf-8");
        response.getWriter().write(text);
    }
}
