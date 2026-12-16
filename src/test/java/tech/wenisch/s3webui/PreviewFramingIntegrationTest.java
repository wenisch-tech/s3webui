// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import tech.wenisch.s3webui.service.S3Service;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The security filters add their own frame header, so only the whole chain shows what a browser gets. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:preview-framing-test;DB_CLOSE_DELAY=-1",
        "spring.flyway.enabled=false",
        "app.encryption-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
})
class PreviewFramingIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private S3Service s3Service;

    private MockMvc mockMvc() {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    private void object(String key, String content) {
        when(s3Service.getObject("b", key)).thenReturn(new ResponseInputStream<>(
                GetObjectResponse.builder().build(),
                AbortableInputStream.create(new ByteArrayInputStream(content.getBytes(StandardCharsets.ISO_8859_1)))));
    }

    @Test
    @WithMockUser
    void onlyPdfPreviewsMayBeFramed() throws Exception {
        object("a.pdf", "%PDF-1.7 content");
        object("a.png", "\u0089PNG\r\n\u001a\n and more");

        mockMvc().perform(get("/api/buckets/b/objects/preview").param("key", "a.pdf"))
                .andExpect(status().isOk())
                .andExpect(header().stringValues("X-Frame-Options", "SAMEORIGIN"));
        mockMvc().perform(get("/api/buckets/b/objects/preview").param("key", "a.png"))
                .andExpect(status().isOk())
                .andExpect(header().stringValues("X-Frame-Options", "DENY"));
    }
}
