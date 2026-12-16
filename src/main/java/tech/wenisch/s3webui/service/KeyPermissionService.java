// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;
import tech.wenisch.s3webui.config.S3ClientFactory;
import tech.wenisch.s3webui.service.S3ConnectionSettingsService.EffectiveS3Settings;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Finds out what the session's S3 key may not do, so that the interface can disable it.
 *
 * <p>S3 cannot be asked, so this tries. Reads are simply made. Uploading is tried with a request that
 * storage has to reject: its checksum does not match, and it replaces a version that does not exist.
 * "Access denied" means no and any other rejection means yes.
 *
 * <p>Nothing else is tried. Deleting cannot be tried without deleting. Changing bucket settings cannot
 * be tried safely: a backend that checks content before permission reveals nothing, and one that accepts
 * the content overwrites the settings, as RustFS does with an unknown CORS method. These count as
 * allowed until storage refuses one.
 *
 * <p>This only decides what the interface offers. Storage enforces the permissions.
 */
@Service
public class KeyPermissionService {

    static final Duration TTL = Duration.ofMinutes(5);
    /** The MD5 of "something else", which no probe sends. */
    private static final String WRONG_MD5 = "bkPZRKsQn9C/7WMB2Uc3AA==";
    private static final String PROBE_KEY = ".s3webui-permission-check-";
    private static final List<String> BUCKET_ACTIONS =
            List.of("delete-bucket", "policy-write", "cors-write", "versioning-write", "lifecycle-write");

    private final S3ConnectionSettingsService connections;
    private final Function<EffectiveS3Settings, S3Client> clients;
    private final Clock clock;
    private final Map<String, Probed> probed = new ConcurrentHashMap<>();
    private final Map<String, Instant> refusals = new ConcurrentHashMap<>();

    private record Probed(Set<String> denied, Instant expires) {
    }

    @Autowired
    public KeyPermissionService(S3ConnectionSettingsService connections, S3ClientFactory factory) {
        this(connections, factory::create, Clock.systemUTC());
    }

    KeyPermissionService(S3ConnectionSettingsService connections, Function<EffectiveS3Settings, S3Client> clients,
                         Clock clock) {
        this.connections = connections;
        this.clients = clients;
        this.clock = clock;
    }

    /** What is denied below this folder of the bucket, e.g. {@code write} or {@code cors-read}. */
    public Set<String> denied(String bucket, String prefix) {
        EffectiveS3Settings settings = connections.getEffectiveSettingsOrThrow();
        String cacheKey = cacheKey(settings, bucket, prefix);
        Probed known = probed.get(cacheKey);
        if (known == null || !clock.instant().isBefore(known.expires())) {
            known = new Probed(probe(settings, bucket, prefix), clock.instant().plus(TTL));
            probed.put(cacheKey, known);
        }
        Set<String> result = new TreeSet<>(known.denied());
        if (refused(cacheKey, "delete")) {
            result.add("delete");
        }
        String wholeBucket = cacheKey(settings, bucket, "");
        BUCKET_ACTIONS.stream().filter(action -> refused(wholeBucket, action)).forEach(result::add);
        return result;
    }

    /** Creating a bucket cannot be tried either. */
    public Set<String> deniedForAccount() {
        return refused(cacheKey(connections.getEffectiveSettingsOrThrow(), "", ""), "create-bucket")
                ? Set.of("create-bucket") : Set.of();
    }

    /** Remembers that storage refused an action, if that is why it failed. */
    public void learn(RuntimeException failure, String action, String bucket, String prefix) {
        if (failure instanceof S3Exception refusal && refusal.statusCode() == 403) {
            refusals.put(cacheKey(connections.getEffectiveSettingsOrThrow(), bucket, prefix) + "\n" + action,
                    clock.instant().plus(TTL));
        }
    }

    /** Forgets everything, e.g. after a policy change. */
    public void invalidate() {
        probed.clear();
        refusals.clear();
    }

    private boolean refused(String cacheKey, String action) {
        Instant until = refusals.get(cacheKey + "\n" + action);
        return until != null && clock.instant().isBefore(until);
    }

    private static String cacheKey(EffectiveS3Settings settings, String bucket, String prefix) {
        return String.join("\n", settings.endpointUrl(), settings.accessKey(), bucket, prefix);
    }

    private Set<String> probe(EffectiveS3Settings settings, String bucket, String prefix) {
        Map<String, Runnable> checks = new LinkedHashMap<>();
        Set<String> denied = new TreeSet<>();
        String key = prefix + PROBE_KEY + UUID.randomUUID();
        try (S3Client client = clients.apply(settings)) {
            checks.put("read", () -> client.getObject(r -> r.bucket(bucket).key(key)).abort());
            checks.put("policy-read", () -> client.getBucketPolicy(r -> r.bucket(bucket)));
            checks.put("cors-read", () -> client.getBucketCors(r -> r.bucket(bucket)));
            checks.put("versioning-read", () -> client.getBucketVersioning(r -> r.bucket(bucket)));
            checks.put("lifecycle-read", () -> client.getBucketLifecycleConfiguration(r -> r.bucket(bucket)));
            checks.put("write", () -> {
                client.putObject(r -> r.bucket(bucket).key(key).contentMD5(WRONG_MD5)
                        .ifMatch("\"no-such-version\""), RequestBody.fromString("permission check"));
                // Accepted after all: leave nothing behind.
                client.deleteObject(r -> r.bucket(bucket).key(key));
            });
            checks.forEach((action, call) -> {
                try {
                    call.run();
                } catch (RuntimeException ex) {
                    if (isDenial(ex)) {
                        denied.add(action);
                    }
                }
            });
        }
        return denied;
    }

    /** Only a clear refusal disables anything; a failure to find out does not. */
    private static boolean isDenial(RuntimeException failure) {
        if (!(failure instanceof S3Exception ex) || ex.statusCode() != 403) {
            return false;
        }
        String code = ex.awsErrorDetails() == null ? null : ex.awsErrorDetails().errorCode();
        return code == null || code.equals("AccessDenied");
    }
}
