// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.metrics;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MetricsEndpointTest {

    private static final String PATH = "/actuator/prometheus";

    static MockMvc mockMvc(WebApplicationContext context) {
        return MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Nested
    @SpringBootTest(properties = {
            "spring.datasource.url=jdbc:h2:mem:metrics-off;DB_CLOSE_DELAY=-1",
            "spring.flyway.enabled=false",
            "app.encryption-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
    })
    class Disabled {
        @Autowired
        WebApplicationContext context;

        @Test
        void isNotThereByDefault() throws Exception {
            mockMvc(context).perform(get(PATH)).andExpect(status().isNotFound());
        }
    }

    @Nested
    @SpringBootTest(properties = {
            "spring.datasource.url=jdbc:h2:mem:metrics-on;DB_CLOSE_DELAY=-1",
            "spring.flyway.enabled=false",
            "app.encryption-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=",
            "app.metrics.enabled=true",
            "app.metrics.token=s3cret",
            "management.prometheus.metrics.export.enabled=true"
    })
    class Enabled {
        @Autowired
        WebApplicationContext context;

        @Test
        void needsTheToken() throws Exception {
            mockMvc(context).perform(get(PATH)).andExpect(status().isUnauthorized());
            mockMvc(context).perform(get(PATH).header("Authorization", "Bearer wrong"))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        void publishesApplicationAndRuntimeMetricsWithoutNamingUsers() throws Exception {
            MockMvc mockMvc = mockMvc(context);
            mockMvc.perform(formLogin("/login").userParameter("email").user("admin@s3webui.local")
                    .password("wrong"));

            mockMvc.perform(get(PATH).header("Authorization", "Bearer s3cret"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("s3webui_build_info{")))
                    .andExpect(content().string(containsString("s3webui_users{role=\"ADMIN\"} 1")))
                    .andExpect(content().string(containsString("s3webui_logins_total{outcome=\"failure\"}")))
                    .andExpect(content().string(containsString("jvm_memory_used_bytes")))
                    .andExpect(content().string(not(containsString("admin@s3webui.local"))));
        }
    }
}
