// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui;

import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;

/** A throwaway private CA, made with the JDK's keytool, and HTTPS servers certified by it. */
public final class TestCertificates {

    private static final char[] PASSWORD = "changeit".toCharArray();

    private final Path dir;
    private final String name;

    private TestCertificates(Path dir, String name) {
        this.dir = dir;
        this.name = name;
    }

    public static TestCertificates createCa(Path dir, String name) throws Exception {
        TestCertificates ca = new TestCertificates(dir, name);
        ca.keytool("-genkeypair", "-alias", "ca", "-keystore", ca.file("ca.p12"), "-keyalg", "RSA",
                "-keysize", "2048", "-validity", "2", "-dname", "CN=" + name, "-ext", "bc:c=ca:true");
        ca.keytool("-exportcert", "-rfc", "-alias", "ca", "-keystore", ca.file("ca.p12"), "-file", ca.file("ca.crt"));
        return ca;
    }

    /** The CA certificate as PEM. */
    public byte[] caPem() throws IOException {
        return Files.readAllBytes(dir.resolve(name + "-ca.crt"));
    }

    /** A self-signed certificate whose validity ended nine days ago, as PEM. */
    public byte[] expiredPem() throws Exception {
        keytool("-genkeypair", "-alias", "old", "-keystore", file("old.p12"), "-keyalg", "RSA", "-keysize", "2048",
                "-startdate", "-10d", "-validity", "1", "-dname", "CN=old-root");
        keytool("-exportcert", "-rfc", "-alias", "old", "-keystore", file("old.p12"), "-file", file("old.crt"));
        return Files.readAllBytes(dir.resolve(name + "-old.crt"));
    }

    /** Starts an HTTPS server on 127.0.0.1 whose certificate carries {@code san}, e.g. {@code ip:127.0.0.1}. */
    public HttpsServer startServer(String san, HttpHandler handler) throws Exception {
        String store = file("server-" + Math.abs(san.hashCode()) + ".p12");
        String request = store + ".csr";
        String signed = store + ".crt";
        if (!Files.exists(Path.of(store))) {
            keytool("-genkeypair", "-alias", "server", "-keystore", store, "-keyalg", "RSA", "-keysize", "2048",
                    "-validity", "2", "-dname", "CN=test-server");
            keytool("-certreq", "-alias", "server", "-keystore", store, "-file", request);
            keytool("-gencert", "-rfc", "-alias", "ca", "-keystore", file("ca.p12"), "-infile", request,
                    "-outfile", signed, "-validity", "2", "-ext", "san=" + san);
            keytool("-importcert", "-noprompt", "-alias", "ca", "-keystore", store, "-file", file("ca.crt"));
            keytool("-importcert", "-noprompt", "-alias", "server", "-keystore", store, "-file", signed);
        }
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(Path.of(store))) {
            keyStore.load(in, PASSWORD);
        }
        KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(keyStore, PASSWORD);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(keys.getKeyManagers(), null, null);

        HttpsServer server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(context));
        server.createContext("/", handler);
        server.start();
        return server;
    }

    private String file(String suffix) {
        return dir.resolve(name + "-" + suffix).toString();
    }

    private void keytool(String... arguments) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
        command.addAll(List.of(arguments));
        if (!"-exportcert".equals(arguments[0]) && !"-gencert".equals(arguments[0])) {
            command.addAll(List.of("-storetype", "PKCS12"));
        }
        command.addAll(List.of("-storepass", "changeit"));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes());
        if (process.waitFor() != 0) {
            throw new IllegalStateException("keytool failed: " + output);
        }
    }
}
