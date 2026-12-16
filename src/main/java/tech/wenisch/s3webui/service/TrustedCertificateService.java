// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tech.wenisch.s3webui.entity.TrustedCertificate;
import tech.wenisch.s3webui.model.TrustedCertificateView;
import tech.wenisch.s3webui.repository.TrustedCertificateRepository;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509ExtendedTrustManager;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.naming.InvalidNameException;
import javax.naming.ldap.LdapName;
import javax.naming.ldap.Rdn;

/**
 * The certificates the application trusts on top of Java's own roots, for every outbound TLS
 * connection. They come from files supplied by the deployment and from the database, where
 * administrators add them at runtime.
 *
 * <p>Trust is only ever extended: hostname verification and certificate validation stay on.
 */
@Slf4j
@Service
public class TrustedCertificateService {

    public static final String SOURCE_DEPLOYMENT = "DEPLOYMENT";
    public static final String SOURCE_ADDED = "ADDED";

    static final int MAX_UPLOAD_BYTES = 100 * 1024;
    private static final int MAX_NAME_LENGTH = 200;
    private static final Duration EXPIRY_WARNING = Duration.ofDays(30);
    /** Picks up rotated deployment files and certificates added through another replica. */
    private static final long REFRESH_SECONDS = 60;
    private static final Pattern PEM_BLOCK = Pattern.compile(
            "-----BEGIN CERTIFICATE-----(.*?)-----END CERTIFICATE-----", Pattern.DOTALL);

    private final TrustedCertificateRepository repository;
    private final String deploymentPath;
    private final Clock clock;
    private final X509ExtendedTrustManager systemTrust;
    private final X509ExtendedTrustManager trustManager = new ReloadableTrustManager();
    private final ScheduledExecutorService refresher;

    private volatile State state;

    /** What the last load found. */
    private record State(X509ExtendedTrustManager delegate, boolean custom,
                         List<DeploymentCertificate> deployment, List<String> problems) {
    }

    private record DeploymentCertificate(String name, X509Certificate certificate) {
    }

    /** The certificates and any deployment files that could not be used. */
    public record Listing(List<TrustedCertificateView> certificates, List<String> problems) {
    }

    public TrustedCertificateService(TrustedCertificateRepository repository,
                                     @Value("${app.tls.trusted-certificates-path:}") String deploymentPath,
                                     Clock clock) {
        this.repository = repository;
        this.deploymentPath = deploymentPath == null ? "" : deploymentPath.trim();
        this.clock = clock;
        this.systemTrust = trustManagerFor(null);
        this.state = new State(systemTrust, false, List.of(), List.of());
        reload();
        this.refresher = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "trusted-certificates");
            thread.setDaemon(true);
            return thread;
        });
        refresher.scheduleWithFixedDelay(this::reload, REFRESH_SECONDS, REFRESH_SECONDS, TimeUnit.SECONDS);
    }

    @PreDestroy
    void shutdown() {
        refresher.shutdownNow();
    }

    // ── Trust ────────────────────────────────────────────────────────────────

    /** Whether anything beyond Java's own roots is trusted. */
    public boolean hasCustomCertificates() {
        return state.custom();
    }

    /** A trust manager that always reflects the current set of certificates. */
    public TrustManager[] trustManagers() {
        return new TrustManager[]{trustManager};
    }

    /** A new context each time, so no TLS session outlives a change to the trusted set. */
    public SSLContext sslContext() {
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, trustManagers(), null);
            return context;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not create a TLS context", e);
        }
    }

    /** Makes this the trust of code that uses the JVM's defaults, such as OIDC discovery. */
    public void installAsJvmDefault() {
        SSLContext context = sslContext();
        SSLContext.setDefault(context);
        HttpsURLConnection.setDefaultSSLSocketFactory(context.getSocketFactory());
    }

    /** Reads both sources again. On failure the previous trust stays in place. */
    public synchronized void reload() {
        try {
            List<String> problems = new ArrayList<>();
            List<DeploymentCertificate> deployment = readDeployment(problems);

            Map<String, X509Certificate> custom = new LinkedHashMap<>();
            deployment.forEach(entry -> custom.put(fingerprint(entry.certificate()), entry.certificate()));
            for (TrustedCertificate stored : repository.findAllByOrderByIdAsc()) {
                try {
                    for (X509Certificate certificate : parse(stored.getPem().getBytes(StandardCharsets.UTF_8))) {
                        custom.put(stored.getFingerprint(), certificate);
                    }
                } catch (IllegalArgumentException e) {
                    problems.add("Stored certificate '" + stored.getName() + "' could not be read.");
                }
            }

            X509ExtendedTrustManager delegate = custom.isEmpty()
                    ? systemTrust
                    : trustManagerFor(keyStoreWith(custom));
            State previous = state;
            state = new State(delegate, !custom.isEmpty(), deployment, List.copyOf(problems));
            if (!problems.equals(previous.problems())) {
                problems.forEach(problem -> log.warn("Trusted certificates: {}", problem));
            }
        } catch (RuntimeException e) {
            log.warn("Could not reload the trusted certificates", e);
        }
    }

    // ── Management ───────────────────────────────────────────────────────────

    public Listing list() {
        reload();
        State current = state;
        List<TrustedCertificateView> views = new ArrayList<>();
        current.deployment().forEach(entry -> views.add(view(null, entry.name(), entry.certificate(),
                SOURCE_DEPLOYMENT, null, null)));
        for (TrustedCertificate stored : repository.findAllByOrderByIdAsc()) {
            Instant now = clock.instant();
            views.add(new TrustedCertificateView(stored.getId(), stored.getName(), stored.getSubject(),
                    stored.getIssuer(), stored.getNotBefore(), stored.getNotAfter(), stored.getFingerprint(),
                    SOURCE_ADDED, stored.getNotAfter().isBefore(now),
                    expiresSoon(stored.getNotAfter(), now), stored.getAddedBy(), stored.getAddedAt()));
        }
        return new Listing(views, current.problems());
    }

    /**
     * Adds every certificate in {@code content} (PEM, a PEM bundle, or DER) that is not yet trusted.
     *
     * @throws IllegalArgumentException when the content is not acceptable or adds nothing new
     */
    public synchronized List<TrustedCertificate> add(String name, byte[] content, String addedBy) {
        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("Choose a certificate file or paste a certificate.");
        }
        if (content.length > MAX_UPLOAD_BYTES) {
            throw new IllegalArgumentException("The certificate input is larger than 100 KB.");
        }
        if (new String(content, StandardCharsets.ISO_8859_1).contains("PRIVATE KEY")) {
            throw new IllegalArgumentException(
                    "This contains a private key. Supply only the certificate; private keys are never stored.");
        }
        List<X509Certificate> certificates = parse(content);
        Instant now = clock.instant();
        for (X509Certificate certificate : certificates) {
            if (certificate.getNotAfter().toInstant().isBefore(now)) {
                throw new IllegalArgumentException("The certificate '" + commonName(certificate) + "' expired on "
                        + certificate.getNotAfter().toInstant().toString().substring(0, 10) + ".");
            }
        }

        reload();
        Map<String, String> known = new LinkedHashMap<>();
        state.deployment().forEach(entry -> known.put(fingerprint(entry.certificate()), entry.name()));
        repository.findAllByOrderByIdAsc().forEach(stored -> known.put(stored.getFingerprint(), stored.getName()));

        List<X509Certificate> fresh = new ArrayList<>();
        String duplicateOf = null;
        for (X509Certificate certificate : certificates) {
            String fingerprint = fingerprint(certificate);
            if (known.containsKey(fingerprint)) {
                duplicateOf = known.get(fingerprint);
            } else {
                known.put(fingerprint, commonName(certificate));
                fresh.add(certificate);
            }
        }
        if (fresh.isEmpty()) {
            throw new IllegalArgumentException("This certificate is already trusted as '" + duplicateOf + "'.");
        }

        String requested = name == null ? "" : name.trim();
        if (requested.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("The name is longer than " + MAX_NAME_LENGTH + " characters.");
        }
        List<TrustedCertificate> saved = new ArrayList<>();
        for (int i = 0; i < fresh.size(); i++) {
            X509Certificate certificate = fresh.get(i);
            String entryName = requested.isEmpty() ? commonName(certificate)
                    : fresh.size() == 1 ? requested : requested + " (" + (i + 1) + ")";
            saved.add(repository.save(TrustedCertificate.builder()
                    .name(truncate(entryName, 255))
                    .pem(toPem(certificate))
                    .fingerprint(fingerprint(certificate))
                    .subject(truncate(certificate.getSubjectX500Principal().getName(), 1024))
                    .issuer(truncate(certificate.getIssuerX500Principal().getName(), 1024))
                    .notBefore(certificate.getNotBefore().toInstant())
                    .notAfter(certificate.getNotAfter().toInstant())
                    .addedBy(addedBy)
                    .addedAt(now)
                    .build()));
        }
        reload();
        return saved;
    }

    /** Removes an added certificate. Deployment certificates cannot be removed here. */
    public synchronized TrustedCertificate remove(Long id) {
        TrustedCertificate stored = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("That certificate no longer exists."));
        repository.delete(stored);
        reload();
        return stored;
    }

    // ── Reading certificates ─────────────────────────────────────────────────

    private List<DeploymentCertificate> readDeployment(List<String> problems) {
        if (deploymentPath.isEmpty()) {
            return List.of();
        }
        Path path = Path.of(deploymentPath);
        List<Path> files;
        if (Files.isDirectory(path)) {
            // Secret mounts keep the real files in "..data" folders and link to them; only the links count.
            try (Stream<Path> entries = Files.list(path)) {
                files = entries.filter(Files::isRegularFile)
                        .filter(TrustedCertificateService::isCertificateFile)
                        .sorted()
                        .toList();
            } catch (IOException e) {
                problems.add("Cannot read the folder " + path + ".");
                return List.of();
            }
        } else if (Files.isRegularFile(path)) {
            files = List.of(path);
        } else {
            problems.add("The configured path " + path + " does not exist.");
            return List.of();
        }

        Map<String, DeploymentCertificate> found = new LinkedHashMap<>();
        for (Path file : files) {
            try {
                List<X509Certificate> certificates = parse(Files.readAllBytes(file));
                String fileName = String.valueOf(file.getFileName());
                for (int i = 0; i < certificates.size(); i++) {
                    String name = certificates.size() == 1 ? fileName : fileName + " (" + (i + 1) + ")";
                    found.putIfAbsent(fingerprint(certificates.get(i)),
                            new DeploymentCertificate(name, certificates.get(i)));
                }
            } catch (IOException | IllegalArgumentException e) {
                problems.add("No certificate could be read from " + file + ".");
            }
        }
        return List.copyOf(found.values());
    }

    private static boolean isCertificateFile(Path file) {
        String name = String.valueOf(file.getFileName()).toLowerCase(Locale.ROOT);
        return !name.startsWith(".") && (name.endsWith(".crt") || name.endsWith(".pem") || name.endsWith(".cer"));
    }

    /** All certificates in PEM text (other blocks and surrounding text are ignored) or in a DER file. */
    static List<X509Certificate> parse(byte[] content) {
        try {
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            List<byte[]> encoded = new ArrayList<>();
            Matcher block = PEM_BLOCK.matcher(new String(content, StandardCharsets.ISO_8859_1));
            while (block.find()) {
                encoded.add(Base64.getMimeDecoder().decode(block.group(1)));
            }
            if (encoded.isEmpty()) {
                encoded.add(content);
            }
            List<X509Certificate> certificates = new ArrayList<>();
            for (byte[] der : encoded) {
                certificates.add((X509Certificate) factory.generateCertificate(new ByteArrayInputStream(der)));
            }
            return certificates;
        } catch (CertificateException | IllegalArgumentException e) {
            throw new IllegalArgumentException("This is not a readable X.509 certificate (PEM or DER).", e);
        }
    }

    static String fingerprint(X509Certificate certificate) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded());
            return HexFormat.ofDelimiter(":").withUpperCase().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not fingerprint a certificate", e);
        }
    }

    private static String toPem(X509Certificate certificate) {
        try {
            return "-----BEGIN CERTIFICATE-----\n"
                    + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                            .encodeToString(certificate.getEncoded())
                    + "\n-----END CERTIFICATE-----\n";
        } catch (CertificateException e) {
            throw new IllegalStateException("Could not encode a certificate", e);
        }
    }

    private static String commonName(X509Certificate certificate) {
        String subject = certificate.getSubjectX500Principal().getName();
        try {
            for (Rdn rdn : new LdapName(subject).getRdns()) {
                if ("CN".equalsIgnoreCase(rdn.getType())) {
                    return String.valueOf(rdn.getValue());
                }
            }
        } catch (InvalidNameException e) {
            log.debug("Unparseable certificate subject", e);
        }
        return subject.isBlank() ? "Unnamed certificate" : subject;
    }

    private TrustedCertificateView view(Long id, String name, X509Certificate certificate, String source,
                                        String addedBy, Instant addedAt) {
        Instant now = clock.instant();
        Instant notAfter = certificate.getNotAfter().toInstant();
        return new TrustedCertificateView(id, name,
                certificate.getSubjectX500Principal().getName(),
                certificate.getIssuerX500Principal().getName(),
                certificate.getNotBefore().toInstant(), notAfter, fingerprint(certificate), source,
                notAfter.isBefore(now), expiresSoon(notAfter, now), addedBy, addedAt);
    }

    private static boolean expiresSoon(Instant notAfter, Instant now) {
        return !notAfter.isBefore(now) && notAfter.isBefore(now.plus(EXPIRY_WARNING));
    }

    private static String truncate(String value, int length) {
        return value.length() <= length ? value : value.substring(0, length);
    }

    // ── Trust managers ───────────────────────────────────────────────────────

    private KeyStore keyStoreWith(Map<String, X509Certificate> custom) {
        try {
            KeyStore keyStore = KeyStore.getInstance(KeyStore.getDefaultType());
            keyStore.load(null, null);
            int index = 0;
            for (X509Certificate root : systemTrust.getAcceptedIssuers()) {
                keyStore.setCertificateEntry("system-" + index++, root);
            }
            for (X509Certificate certificate : custom.values()) {
                keyStore.setCertificateEntry("custom-" + index++, certificate);
            }
            return keyStore;
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException("Could not build the trust store", e);
        }
    }

    /** The JDK's trust manager over {@code keyStore}, or over the JVM's own roots when {@code null}. */
    private static X509ExtendedTrustManager trustManagerFor(KeyStore keyStore) {
        try {
            TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            factory.init(keyStore);
            for (TrustManager manager : factory.getTrustManagers()) {
                if (manager instanceof X509ExtendedTrustManager extended) {
                    return extended;
                }
            }
            throw new IllegalStateException("The JVM provides no X.509 trust manager");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not build a trust manager", e);
        }
    }

    /** Forwards to the current delegate. The socket and engine overloads keep hostname checks intact. */
    private final class ReloadableTrustManager extends X509ExtendedTrustManager {

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            state.delegate().checkClientTrusted(chain, authType);
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            state.delegate().checkServerTrusted(chain, authType);
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket)
                throws CertificateException {
            state.delegate().checkClientTrusted(chain, authType, socket);
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket)
                throws CertificateException {
            state.delegate().checkServerTrusted(chain, authType, socket);
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine)
                throws CertificateException {
            state.delegate().checkClientTrusted(chain, authType, engine);
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine)
                throws CertificateException {
            state.delegate().checkServerTrusted(chain, authType, engine);
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return state.delegate().getAcceptedIssuers();
        }
    }
}
