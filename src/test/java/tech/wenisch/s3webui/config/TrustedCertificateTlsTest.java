// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.config;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import software.amazon.awssdk.services.s3.S3Client;
import tech.wenisch.s3webui.TestCertificates;
import tech.wenisch.s3webui.entity.TrustedCertificate;
import tech.wenisch.s3webui.repository.TrustedCertificateRepository;
import tech.wenisch.s3webui.service.S3ConnectionSettingsService.EffectiveS3Settings;
import tech.wenisch.s3webui.service.TrustedCertificateService;
import tech.wenisch.s3webui.service.UserService;
import tech.wenisch.s3webui.service.iam.RustFsAdminClient;
import tools.jackson.databind.json.JsonMapper;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Each outbound client against a real HTTPS server certified by a private CA. */
class TrustedCertificateTlsTest {

    private static TestCertificates ca;

    private final AtomicInteger requests = new AtomicInteger();
    private HttpsServer server;
    private TrustedCertificateService untrusting;
    private TrustedCertificateService trusting;

    @BeforeAll
    static void createCa(@TempDir Path dir) throws Exception {
        ca = TestCertificates.createCa(dir, "private-root");
    }

    @BeforeEach
    void services(@TempDir Path dir) throws Exception {
        TrustedCertificateRepository repository = mock(TrustedCertificateRepository.class);
        when(repository.findAllByOrderByIdAsc()).thenReturn(List.<TrustedCertificate>of());
        Path file = Files.write(dir.resolve("ca.crt"), ca.caPem());
        untrusting = new TrustedCertificateService(repository, "", Clock.systemUTC());
        trusting = new TrustedCertificateService(repository, file.toString(), Clock.systemUTC());
        server = ca.startServer("ip:127.0.0.1", exchange -> {
            requests.incrementAndGet();
            listBuckets(exchange);
        });
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void theS3ClientNeedsTheCa() {
        assertThatThrownBy(() -> listBuckets(untrusting, url(server))).hasStackTraceContaining("PKIX");
        assertThatCode(() -> listBuckets(trusting, url(server))).doesNotThrowAnyException();
    }

    @Test
    void aTrustedCaDoesNotSwitchOffTheHostnameCheck() throws Exception {
        HttpsServer other = ca.startServer("dns:storage.invalid", TrustedCertificateTlsTest::listBuckets);
        try {
            assertThatThrownBy(() -> listBuckets(trusting, url(other))).hasStackTraceContaining("subject alternative");
        } finally {
            other.stop(0);
        }
    }

    @Test
    void theRustFsClientNeedsTheCa() {
        EffectiveS3Settings settings = settings(url(server));
        JsonMapper json = JsonMapper.builder().build();

        assertThatThrownBy(() -> new RustFsAdminClient(settings, json).isRustFs()).hasStackTraceContaining("PKIX");
        assertThat(requests).hasValue(0);

        // With the CA the request arrives; the stub's XML answer is then rejected as a non-RustFS reply.
        assertThatThrownBy(() -> new RustFsAdminClient(settings, json, trusting.sslContext()).isRustFs())
                .hasMessageContaining("invalid JSON");
        assertThat(requests.get()).isPositive();
    }

    @Test
    void theOidcTokenClientNeedsTheCa() {
        assertThatThrownBy(() -> securityConfig(untrusting).trustedRestClient().get().uri(url(server))
                .retrieve().toBodilessEntity()).hasStackTraceContaining("PKIX");
        assertThatCode(() -> securityConfig(trusting).trustedRestClient().get().uri(url(server))
                .retrieve().toBodilessEntity()).doesNotThrowAnyException();
    }

    @Test
    void theJvmDefaultUsedByOidcDiscoveryCanCarryTheCa() throws Exception {
        SSLContext context = SSLContext.getDefault();
        SSLSocketFactory factory = HttpsURLConnection.getDefaultSSLSocketFactory();
        try {
            trusting.installAsJvmDefault();
            HttpsURLConnection connection = (HttpsURLConnection) URI.create(url(server)).toURL().openConnection();
            assertThat(connection.getResponseCode()).isEqualTo(200);
        } finally {
            SSLContext.setDefault(context);
            HttpsURLConnection.setDefaultSSLSocketFactory(factory);
        }
    }

    private static SecurityConfig securityConfig(TrustedCertificateService trust) {
        return new SecurityConfig(new OidcProperties(), mock(UserService.class), new AuthenticationProperties(), trust);
    }

    private static void listBuckets(TrustedCertificateService trust, String endpoint) {
        try (S3Client client = new S3ClientFactory(trust).create(settings(endpoint))) {
            client.listBuckets();
        }
    }

    private static EffectiveS3Settings settings(String endpoint) {
        return new EffectiveS3Settings("key", "secret", endpoint, "us-east-1", false);
    }

    private static String url(HttpsServer server) {
        return "https://127.0.0.1:" + server.getAddress().getPort();
    }

    private static void listBuckets(HttpExchange exchange) throws IOException {
        byte[] body = "<ListAllMyBucketsResult><Buckets/></ListAllMyBucketsResult>".getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/xml");
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}
