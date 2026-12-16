// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriUtils;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;
import tech.wenisch.s3webui.entity.SiteAccess;
import tech.wenisch.s3webui.entity.WebSite;
import tech.wenisch.s3webui.service.SiteService;
import tech.wenisch.s3webui.service.SiteStorage;
import tech.wenisch.s3webui.service.SiteTickets;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Serves hosted sites. There is no session here: protected sites need the pass that
 * {@link SiteAccessController} hands out. S3 errors are never passed on to visitors.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class SiteController {

    private static final Map<String, String> TYPES = Map.ofEntries(
            Map.entry("html", "text/html"), Map.entry("htm", "text/html"), Map.entry("css", "text/css"),
            Map.entry("js", "text/javascript"), Map.entry("mjs", "text/javascript"),
            Map.entry("json", "application/json"), Map.entry("map", "application/json"),
            Map.entry("webmanifest", "application/manifest+json"), Map.entry("xml", "application/xml"),
            Map.entry("txt", "text/plain"), Map.entry("svg", "image/svg+xml"), Map.entry("png", "image/png"),
            Map.entry("jpg", "image/jpeg"), Map.entry("jpeg", "image/jpeg"), Map.entry("gif", "image/gif"),
            Map.entry("webp", "image/webp"), Map.entry("avif", "image/avif"), Map.entry("ico", "image/x-icon"),
            Map.entry("woff", "font/woff"), Map.entry("woff2", "font/woff2"), Map.entry("ttf", "font/ttf"),
            Map.entry("otf", "font/otf"), Map.entry("wasm", "application/wasm"),
            Map.entry("pdf", "application/pdf"), Map.entry("mp4", "video/mp4"), Map.entry("webm", "video/webm"),
            Map.entry("mp3", "audio/mpeg"));

    private static final Pattern TICKET = Pattern.compile("(~[0-9]{1,12}\\.[A-Za-z0-9_-]{43})(/|$)");

    private final SiteService siteService;
    private final SiteStorage storage;
    private final SiteTickets tickets;

    @GetMapping({"/sites/{name}", "/sites/{name}/**"})
    public void serve(@PathVariable String name,
                      @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch,
                      HttpServletRequest request, HttpServletResponse response) throws IOException {
        WebSite site = siteService.find(name).orElse(null);
        if (site == null) {
            notFound(response);
            return;
        }
        // Cut at the slash, not after the decoded name: the address may spell the name with escapes.
        String uri = request.getRequestURI().substring((request.getContextPath() + "/sites/").length());
        int slash = uri.indexOf('/');
        if (slash < 0) {
            // Relative, so that it also holds behind a proxy that changes the address.
            redirect(response, name + "/");
            return;
        }
        String below = uri.substring(slash + 1);
        Matcher pass = TICKET.matcher(below);
        String ticket = null;
        if (pass.lookingAt()) {
            ticket = pass.group(1);
            if (pass.group(2).isEmpty()) {
                redirect(response, ticket + "/");
                return;
            }
            below = below.substring(pass.end());
        }
        String path = sitePath(below);
        if (path == null) {
            notFound(response);
            return;
        }
        if (site.effectiveAccess() != SiteAccess.PUBLIC) {
            response.setHeader(HttpHeaders.CACHE_CONTROL, "private, no-cache");
            // The address holds the pass; links to other places must not take it along.
            response.setHeader("Referrer-Policy", "no-referrer");
            if (ticket == null || !tickets.isValid(site, ticket)) {
                if (isNavigation(request)) {
                    redirect(response, signIn(request, name, path));
                } else {
                    response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
                }
                return;
            }
        }
        String file = path.isEmpty() || path.endsWith("/") ? path + site.getIndexDocument() : path;
        try {
            S3Client client = storage.client(site.getCredentialId());
            if (send(client, site, file, ifNoneMatch, 200, request, response)) {
                return;
            }
            // A folder named without its slash: relative links in its index page need it.
            if (file.equals(path) && exists(client, site, path + "/" + site.getIndexDocument())) {
                redirect(response, UriUtils.encodePathSegment(path.substring(path.lastIndexOf('/') + 1),
                        StandardCharsets.UTF_8) + "/");
                return;
            }
            if (site.getErrorDocument() == null
                    || !send(client, site, site.getErrorDocument(), null, 404, request, response)) {
                notFound(response);
            }
        } catch (RuntimeException ex) {
            log.warn("Hosted site {} could not serve {}: {}", name, file, ex.toString());
            if (!response.isCommitted()) {
                response.sendError(HttpServletResponse.SC_BAD_GATEWAY);
            }
        }
    }

    /**
     * Whether the browser is going to the page, rather than loading it into one. Older browsers, and any
     * browser on plain HTTP, send no fetch metadata; only navigations ask for HTML there.
     */
    static boolean isNavigation(HttpServletRequest request) {
        String destination = request.getHeader("Sec-Fetch-Dest");
        if (destination != null) {
            return destination.equals("document") || destination.equals("iframe") || destination.equals("frame");
        }
        String accept = request.getHeader(HttpHeaders.ACCEPT);
        return accept != null && accept.contains("text/html");
    }

    private static String signIn(HttpServletRequest request, String name, String path) {
        String target = request.getContextPath() + "/site-access/" + UriUtils.encodePathSegment(name,
                StandardCharsets.UTF_8) + "?path=" + encodeParameter(path);
        return request.getQueryString() == null ? target
                : target + "&query=" + encodeParameter(request.getQueryString());
    }

    private static String encodeParameter(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** The decoded path below the site, or null if it could lead anywhere else. */
    static String sitePath(String encoded) {
        String path;
        try {
            path = UriUtils.decode(encoded, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return null;
        }
        String trimmed = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        boolean unsafe = !path.isEmpty() && (path.contains("\\") || Arrays.stream(trimmed.split("/", -1))
                .anyMatch(part -> part.isEmpty() || part.equals(".") || part.equals("..")));
        return unsafe ? null : path;
    }

    static String contentType(String key, String stored) {
        String type = TYPES.get(key.substring(key.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT));
        if (type == null) {
            return stored == null || stored.isBlank() ? "application/octet-stream" : stored;
        }
        boolean text = type.startsWith("text/") || type.endsWith("json") || type.endsWith("xml");
        return text ? type + "; charset=utf-8" : type;
    }

    /** Writes the object; false, with nothing written, if there is none. */
    private boolean send(S3Client client, WebSite site, String file, String ifNoneMatch, int status,
                         HttpServletRequest request, HttpServletResponse response) throws IOException {
        String key = site.getPrefix() + file;
        try {
            if ("HEAD".equals(request.getMethod())) {
                HeadObjectResponse head = client.headObject(
                        HeadObjectRequest.builder().bucket(site.getBucket()).key(key).build());
                headers(response, status, contentType(key, head.contentType()), head.eTag(), head.contentLength());
                return true;
            }
            try (ResponseInputStream<GetObjectResponse> stream = client.getObject(GetObjectRequest.builder()
                    .bucket(site.getBucket()).key(key).ifNoneMatch(ifNoneMatch).build())) {
                GetObjectResponse meta = stream.response();
                headers(response, status, contentType(key, meta.contentType()), meta.eTag(), meta.contentLength());
                stream.transferTo(response.getOutputStream());
                return true;
            }
        } catch (S3Exception ex) {
            if (ex.statusCode() == 304) {
                response.setStatus(HttpServletResponse.SC_NOT_MODIFIED);
                response.setHeader(HttpHeaders.ETAG, ifNoneMatch);
                return true;
            }
            // Without permission to list, S3 answers 403 for a missing object.
            if (ex.statusCode() == 404 || ex.statusCode() == 403) {
                return false;
            }
            throw ex;
        }
    }

    private static boolean exists(S3Client client, WebSite site, String file) {
        try {
            client.headObject(HeadObjectRequest.builder().bucket(site.getBucket()).key(site.getPrefix() + file).build());
            return true;
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404 || ex.statusCode() == 403) {
                return false;
            }
            throw ex;
        }
    }

    private static void headers(HttpServletResponse response, int status, String type, String etag, Long length) {
        response.setStatus(status);
        response.setContentType(type);
        if (etag != null && status == 200) {
            response.setHeader(HttpHeaders.ETAG, etag);
        }
        if (length != null) {
            response.setContentLengthLong(length);
        }
    }

    private static void redirect(HttpServletResponse response, String location) {
        response.setStatus(HttpServletResponse.SC_FOUND);
        response.setHeader(HttpHeaders.LOCATION, location);
    }

    private static void notFound(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_NOT_FOUND);
        response.setContentType("text/plain; charset=utf-8");
        response.getWriter().write("Not found");
    }
}
