// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tech.wenisch.s3webui.TestCertificates;
import tech.wenisch.s3webui.entity.TrustedCertificate;
import tech.wenisch.s3webui.model.TrustedCertificateView;
import tech.wenisch.s3webui.repository.TrustedCertificateRepository;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TrustedCertificateServiceTest {

    private static TestCertificates first;
    private static TestCertificates second;

    @TempDir
    Path mount;

    private TrustedCertificateService service;

    @BeforeAll
    static void createCas(@TempDir Path dir) throws Exception {
        first = TestCertificates.createCa(dir, "first-root");
        second = TestCertificates.createCa(dir, "second-root");
    }

    @AfterEach
    void stop() {
        if (service != null) {
            service.shutdown();
        }
    }

    /** A repository backed by a list. */
    static TrustedCertificateRepository repository() {
        List<TrustedCertificate> rows = new ArrayList<>();
        AtomicLong ids = new AtomicLong();
        TrustedCertificateRepository repository = mock(TrustedCertificateRepository.class);
        when(repository.findAllByOrderByIdAsc()).thenAnswer(call -> List.copyOf(rows));
        when(repository.save(any())).thenAnswer(call -> {
            TrustedCertificate row = call.getArgument(0);
            row.setId(ids.incrementAndGet());
            rows.add(row);
            return row;
        });
        when(repository.findById(any())).thenAnswer(call -> rows.stream()
                .filter(row -> row.getId().equals(call.getArgument(0))).findFirst().map(Optional::of)
                .orElse(Optional.empty()));
        org.mockito.Mockito.doAnswer(call -> rows.remove((TrustedCertificate) call.getArgument(0)))
                .when(repository).delete(any());
        return repository;
    }

    private TrustedCertificateService start(String path) {
        service = new TrustedCertificateService(repository(), path, Clock.systemUTC());
        return service;
    }

    @Test
    void nothingIsAddedToTheJavaRootsByDefault() {
        start("");
        assertThat(service.hasCustomCertificates()).isFalse();
        assertThat(service.list().certificates()).isEmpty();
        assertThat(service.list().problems()).isEmpty();
    }

    @Test
    void addingAndRemovingChangesWhatIsTrusted() throws Exception {
        start("");
        int roots = issuers().length;

        TrustedCertificate added = service.add("Corporate root", first.caPem(), "admin@example.com").get(0);

        assertThat(service.hasCustomCertificates()).isTrue();
        assertThat(issuers()).hasSize(roots + 1);
        TrustedCertificateView view = service.list().certificates().get(0);
        assertThat(view.name()).isEqualTo("Corporate root");
        assertThat(view.subject()).isEqualTo("CN=first-root");
        assertThat(view.source()).isEqualTo("ADDED");
        assertThat(view.expiresSoon()).isTrue();
        assertThat(view.fingerprint()).matches("([0-9A-F]{2}:){31}[0-9A-F]{2}");

        service.remove(added.getId());
        assertThat(service.hasCustomCertificates()).isFalse();
        assertThat(issuers()).hasSize(roots);
    }

    @Test
    void aBundleAddsEveryNewCertificateAndNamesItAfterItsSubject() throws Exception {
        start("");
        service.add(null, first.caPem(), null);

        assertThat(service.add("", concat(first.caPem(), second.caPem()), null))
                .extracting(TrustedCertificate::getName).containsExactly("second-root");
    }

    @Test
    void derIsAcceptedAsWellAsPem() throws Exception {
        start("");
        byte[] der = TrustedCertificateService.parse(first.caPem()).get(0).getEncoded();

        assertThat(service.add("der", der, null)).hasSize(1);
    }

    @Test
    void unusableInputIsRefusedWithAReason() throws Exception {
        start("");
        service.add("one", first.caPem(), null);
        byte[] withKey = concat(second.caPem(),
                "-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----\n".getBytes(StandardCharsets.US_ASCII));

        assertThatThrownBy(() -> service.add("again", first.caPem(), null)).hasMessageContaining("already trusted as 'one'");
        assertThatThrownBy(() -> service.add("key", withKey, null)).hasMessageContaining("private key");
        assertThatThrownBy(() -> service.add("old", first.expiredPem(), null)).hasMessageContaining("expired");
        assertThatThrownBy(() -> service.add("junk", "hello".getBytes(StandardCharsets.UTF_8), null))
                .hasMessageContaining("not a readable");
        assertThatThrownBy(() -> service.add("empty", new byte[0], null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.add("big", new byte[200 * 1024], null)).hasMessageContaining("100 KB");
        assertThat(service.list().certificates()).hasSize(1);
    }

    @Test
    void certificatesFromAMountedFolderAreListedAsDeploymentOnes() throws Exception {
        // The layout of a Kubernetes Secret mount: real files in "..data", links next to it.
        Path data = Files.createDirectory(mount.resolve("..data"));
        Files.write(data.resolve("ca.crt"), first.caPem());
        Files.createSymbolicLink(mount.resolve("ca.crt"), data.resolve("ca.crt"));
        Files.writeString(mount.resolve("broken.pem"), "not a certificate");
        Files.writeString(mount.resolve("notes.txt"), "ignored");

        start(mount.toString());

        assertThat(service.hasCustomCertificates()).isTrue();
        assertThat(service.list().certificates()).singleElement().satisfies(view -> {
            assertThat(view.id()).isNull();
            assertThat(view.name()).isEqualTo("ca.crt");
            assertThat(view.source()).isEqualTo("DEPLOYMENT");
        });
        assertThat(service.list().problems()).singleElement().asString().contains("broken.pem");
        assertThatThrownBy(() -> service.add("dup", first.caPem(), null)).hasMessageContaining("already trusted");

        Files.write(mount.resolve("second.pem"), second.caPem());
        service.reload();
        assertThat(service.list().certificates()).hasSize(2);
    }

    @Test
    void aSingleFileWorksAndAMissingPathIsReported() throws Exception {
        Path file = Files.write(mount.resolve("root.crt"), first.caPem());
        assertThat(start(file.toString()).list().certificates()).hasSize(1);
        service.shutdown();

        assertThat(start(mount.resolve("nowhere").toString()).list().problems())
                .singleElement().asString().contains("does not exist");
    }

    private X509Certificate[] issuers() {
        return ((javax.net.ssl.X509TrustManager) service.trustManagers()[0]).getAcceptedIssuers();
    }

    private static byte[] concat(byte[] one, byte[] two) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(one);
        out.write(two);
        return out.toByteArray();
    }
}
