// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import tech.wenisch.s3webui.entity.GrantType;
import tech.wenisch.s3webui.entity.SiteAccess;
import tech.wenisch.s3webui.entity.SiteGrant;
import tech.wenisch.s3webui.entity.WebSite;
import tech.wenisch.s3webui.repository.WebSiteRepository;
import tech.wenisch.s3webui.service.SiteStorage;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Published websites through the real security filters: public, but sandboxed. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:site-test;DB_CLOSE_DELAY=-1",
        "spring.flyway.enabled=false",
        "app.encryption-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
})
class SiteIntegrationTest {

    private static final String ID = "3f2b8a52-0000-4000-8000-000000000001";
    private static final String NAME = "demo";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private WebSiteRepository sites;

    @MockitoBean
    private SiteStorage storage;

    private final S3Client s3 = mock(S3Client.class);

    private final Map<String, String> objects = Map.of(
            "web/index.html", "<h1>home</h1>",
            "web/docs/index.html", "<h1>docs</h1>",
            "web/404.html", "<h1>gone</h1>");

    @BeforeEach
    void publishSite() {
        sites.save(WebSite.builder().id(ID).name(NAME).credentialId("env").bucket("b").prefix("web/")
                .indexDocument("index.html").errorDocument("404.html").ownerName("publisher@example.com")
                .createdAt(Instant.now()).build());
        when(storage.client("env")).thenReturn(s3);
        when(s3.getObject(any(GetObjectRequest.class))).thenAnswer(call -> {
            String text = objects.get(call.<GetObjectRequest>getArgument(0).key());
            if (text == null) {
                throw NoSuchKeyException.builder().statusCode(404).message("secret backend text").build();
            }
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            return new ResponseInputStream<>(GetObjectResponse.builder().contentLength((long) bytes.length)
                    .eTag("\"v1\"").build(), AbortableInputStream.create(new ByteArrayInputStream(bytes)));
        });
        when(s3.headObject(any(HeadObjectRequest.class))).thenAnswer(call -> {
            if (!objects.containsKey(call.<HeadObjectRequest>getArgument(0).key())) {
                throw NoSuchKeyException.builder().statusCode(404).build();
            }
            return HeadObjectResponse.builder().contentLength(1L).build();
        });
    }

    private MockMvc mockMvc() {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
    }

    @Test
    void anyoneReadsTheSiteInASandboxWithoutCookiesOrSession() throws Exception {
        var result = mockMvc().perform(get("/sites/" + NAME + "/"))
                .andExpect(status().isOk())
                .andExpect(content().string("<h1>home</h1>"))
                .andExpect(header().string("Content-Type", "text/html; charset=utf-8"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Access-Control-Allow-Origin", "*"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"))
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andReturn();

        assertThat(result.getResponse().getHeader("Content-Security-Policy"))
                .startsWith("sandbox ").doesNotContain("allow-same-origin");
        assertThat(result.getRequest().getSession(false)).isNull();
    }

    @Test
    void foldersAndMissingFilesBehaveLikeAWebServer() throws Exception {
        mockMvc().perform(get("/sites/" + NAME)).andExpect(redirectedUrl(NAME + "/"));
        mockMvc().perform(get("/sites/" + NAME + "/docs")).andExpect(redirectedUrl("docs/"));
        mockMvc().perform(get("/sites/" + NAME + "/docs/"))
                .andExpect(status().isOk()).andExpect(content().string("<h1>docs</h1>"));
        mockMvc().perform(get("/sites/" + NAME + "/nope.js"))
                .andExpect(status().isNotFound())
                .andExpect(content().string("<h1>gone</h1>"))
                .andExpect(header().exists("Content-Security-Policy"));
        mockMvc().perform(get("/sites/unknown/"))
                .andExpect(status().isNotFound())
                .andExpect(header().exists("Content-Security-Policy"));
    }

    @Test
    void readsOnlyBelowThePublishedFolder() throws Exception {
        mockMvc().perform(get("/sites/" + NAME + "/docs/index.html")).andExpect(status().isOk());

        ArgumentCaptor<GetObjectRequest> request = ArgumentCaptor.forClass(GetObjectRequest.class);
        verify(s3).getObject(request.capture());
        assertThat(request.getValue().key()).isEqualTo("web/docs/index.html");
    }

    @Test
    void acceptsNoWrites() throws Exception {
        mockMvc().perform(post("/sites/" + NAME + "/")).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void managingSitesStillNeedsASignInAndThePermission() throws Exception {
        mockMvc().perform(get("/api/sites")).andExpect(status().is3xxRedirection());
    }

    @Test
    @WithMockUser("someone@example.com")
    void refusesToPublishWithoutThePermission() throws Exception {
        mockMvc().perform(post("/api/sites").with(csrf()).contentType("application/json")
                        .content("{\"bucket\":\"b\"}"))
                .andExpect(status().isForbidden());
    }

    private void protect(SiteAccess access) {
        WebSite site = sites.findById(ID).orElseThrow();
        site.setAccess(access);
        site.setGrants(new ArrayList<>(List.of(new SiteGrant(GrantType.USER, "reader@example.com"))));
        sites.save(site);
    }

    @Test
    void protectedSitesSendNavigationsToSignInAndRefuseEverythingElse() throws Exception {
        protect(SiteAccess.AUTHENTICATED);

        mockMvc().perform(get("/sites/demo/docs/").header("Sec-Fetch-Dest", "document"))
                .andExpect(redirectedUrl("/site-access/demo?path=docs%2F"));
        mockMvc().perform(get("/sites/demo/docs/").header("Sec-Fetch-Dest", "script"))
                .andExpect(status().isUnauthorized());
        mockMvc().perform(get("/sites/demo/~9999999999." + "a".repeat(43) + "/").header("Sec-Fetch-Dest", "image"))
                .andExpect(status().isUnauthorized());
        // Signing in happens in the application.
        mockMvc().perform(get("/site-access/demo").header("Sec-Fetch-Dest", "document"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    @WithMockUser("reader@example.com")
    void thePassOpensTheSiteWithoutASession() throws Exception {
        protect(SiteAccess.RESTRICTED);

        String location = mockMvc().perform(get("/site-access/demo").param("path", "docs/")
                        .header("Sec-Fetch-Dest", "document"))
                .andExpect(status().isFound())
                .andReturn().getResponse().getHeader("Location");
        assertThat(location).matches("/sites/demo/~\\d+\\.[\\w-]{43}/docs/");

        var served = mockMvc().perform(get(location).with(anonymous()))
                .andExpect(status().isOk())
                .andExpect(content().string("<h1>docs</h1>"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("Cache-Control", "private, no-cache"))
                .andReturn();
        assertThat(served.getResponse().getHeader("Content-Security-Policy")).startsWith("sandbox ");

        // A page loading the check as a script gets no pass.
        mockMvc().perform(get("/site-access/demo").header("Sec-Fetch-Dest", "script"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser("stranger@example.com")
    void restrictedSitesRefuseOtherUsers() throws Exception {
        protect(SiteAccess.RESTRICTED);

        mockMvc().perform(get("/site-access/demo").header("Sec-Fetch-Dest", "document"))
                .andExpect(status().isForbidden());
    }
}
