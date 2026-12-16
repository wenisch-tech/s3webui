// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Everything the sign-in page loads must be public while authentication is on. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:login-assets-test;DB_CLOSE_DELAY=-1",
        "spring.flyway.enabled=false",
        "app.encryption-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
})
class LoginPageAssetsIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc() {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/fonts/inter/InterVariable.woff2",
            "/fonts/jetbrains-mono/JetBrainsMono-Regular.woff2",
            "/img/logo.png"
    })
    void signInPageAssetsDoNotRequireLogin(String path) throws Exception {
        mockMvc().perform(get(path)).andExpect(status().isOk());
    }

    @Test
    void thePagesThemselvesStillRequireLogin() throws Exception {
        mockMvc().perform(get("/")).andExpect(status().is3xxRedirection());
    }
}
