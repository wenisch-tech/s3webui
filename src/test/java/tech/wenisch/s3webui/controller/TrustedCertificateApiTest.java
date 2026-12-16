// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.controller;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tech.wenisch.s3webui.TestCertificates;

import java.nio.file.Path;
import java.util.Base64;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:certificate-api-test;DB_CLOSE_DELAY=-1",
        "spring.flyway.enabled=false",
        "app.encryption-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
})
class TrustedCertificateApiTest {

    @Autowired
    private WebApplicationContext context;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    @WithMockUser(username = "admin@s3webui.local", roles = "ADMIN")
    void anAdministratorAddsListsAndRemovesACertificate(@TempDir Path dir) throws Exception {
        String data = Base64.getEncoder().encodeToString(TestCertificates.createCa(dir, "api-root").caPem());

        mockMvc.perform(post("/api/admin/certificates").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Lab root\", \"data\": \"" + data + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added[0]").value("Lab root"));

        String listing = mockMvc.perform(get("/api/admin/certificates"))
                .andExpect(jsonPath("$.certificates[0].subject").value("CN=api-root"))
                .andExpect(jsonPath("$.certificates[0].addedBy").value("admin@s3webui.local"))
                .andReturn().getResponse().getContentAsString();
        Integer id = JsonPath.read(listing, "$.certificates[0].id");

        mockMvc.perform(get("/api/history"))
                .andExpect(jsonPath("$[0].resourceType").value("CERTIFICATE"));
        mockMvc.perform(delete("/api/admin/certificates/" + id).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/admin/certificates"))
                .andExpect(jsonPath("$.certificates").isEmpty());
    }

    @Test
    @WithMockUser(username = "admin@s3webui.local", roles = "ADMIN")
    void badInputIsAClientError() throws Exception {
        mockMvc.perform(post("/api/admin/certificates").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pem\": \"nonsense\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = "user@s3webui.local", roles = "USER")
    void otherUsersAreRefused() throws Exception {
        mockMvc.perform(get("/api/admin/certificates")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/certificates").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pem\": \"x\"}"))
                .andExpect(status().isForbidden());
    }
}
