// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class SiteControllerTest {

    @Test
    void decodesPathsBelowTheSite() {
        assertThat(SiteController.sitePath("")).isEmpty();
        assertThat(SiteController.sitePath("assets/app.js")).isEqualTo("assets/app.js");
        assertThat(SiteController.sitePath("docs/")).isEqualTo("docs/");
        assertThat(SiteController.sitePath("My%20Page+1%C3%A4.html")).isEqualTo("My Page+1\u00e4.html");
    }

    @ParameterizedTest
    @ValueSource(strings = {"..", "../secret", "a/../../secret", "a/..", "%2e%2e/secret", "a/%2E%2E/b",
            "..%2fsecret", "./a", "a//b", "/a", "a%5C..%5Cb", "%zz"})
    void refusesPathsThatCouldLeadElsewhere(String path) {
        assertThat(SiteController.sitePath(path)).isNull();
    }

    @Test
    void takesTheContentTypeFromTheExtensionBeforeTheStoredOne() {
        assertThat(SiteController.contentType("a/index.HTML", "application/octet-stream"))
                .isEqualTo("text/html; charset=utf-8");
        assertThat(SiteController.contentType("app.mjs", null)).isEqualTo("text/javascript; charset=utf-8");
        assertThat(SiteController.contentType("logo.png", "text/html")).isEqualTo("image/png");
        assertThat(SiteController.contentType("data.bin", "application/x-thing")).isEqualTo("application/x-thing");
        assertThat(SiteController.contentType("noextension", null)).isEqualTo("application/octet-stream");
    }

    @Test
    void tellsNavigationsFromSubresourcesWithAndWithoutFetchMetadata() {
        MockHttpServletRequest modern = new MockHttpServletRequest();
        modern.addHeader("Sec-Fetch-Dest", "script");
        modern.addHeader("Accept", "text/html");
        assertThat(SiteController.isNavigation(modern)).isFalse();

        MockHttpServletRequest overHttp = new MockHttpServletRequest();
        overHttp.addHeader("Accept", "text/html,application/xhtml+xml,*/*;q=0.8");
        assertThat(SiteController.isNavigation(overHttp)).isTrue();

        MockHttpServletRequest script = new MockHttpServletRequest();
        script.addHeader("Accept", "*/*");
        assertThat(SiteController.isNavigation(script)).isFalse();
    }
}
