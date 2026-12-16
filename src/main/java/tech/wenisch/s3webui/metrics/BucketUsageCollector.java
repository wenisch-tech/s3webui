// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.metrics;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MultiGauge;
import io.micrometer.core.instrument.Tags;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.Bucket;
import software.amazon.awssdk.services.s3.model.ListMultipartUploadsRequest;
import software.amazon.awssdk.services.s3.model.ListMultipartUploadsResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Object;
import tech.wenisch.s3webui.config.S3ClientFactory;
import tech.wenisch.s3webui.entity.S3Credential;
import tech.wenisch.s3webui.model.ResolvedCredential;
import tech.wenisch.s3webui.service.S3ConnectionSettingsService.EffectiveS3Settings;
import tech.wenisch.s3webui.service.S3CredentialAccessService;
import tech.wenisch.s3webui.service.S3CredentialService;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Storage usage per bucket, found by listing every bucket the application's own keys (stored keys and
 * the environment key) can see. Listing costs requests and time, so it runs in the background on an
 * interval; a Prometheus scrape only reads the result of the last scan.
 *
 * <p>A bucket reachable through several keys of the same endpoint is counted once.
 */
@Slf4j
@Component
public class BucketUsageCollector {

    private static final long INITIAL_DELAY_SECONDS = 10;
    private static final String ENV_CREDENTIAL_ID = "env";

    private final S3CredentialService credentialService;
    private final S3CredentialAccessService accessService;
    private final S3ClientFactory clientFactory;
    private final Clock clock;
    private final boolean enabled;
    private final long intervalMinutes;

    private final MultiGauge sizeBytes;
    private final MultiGauge objects;
    private final MultiGauge largestBytes;
    private final MultiGauge lastModified;
    private final MultiGauge incompleteUploads;
    private final MultiGauge storageClassBytes;
    private final MultiGauge scanSuccess;
    private final MultiGauge keyUp;
    private final AtomicLong lastScanCompleted = new AtomicLong();
    private final AtomicLong lastScanMillis = new AtomicLong();

    /** The last result per bucket, kept so that a failing scan does not make a bucket disappear. */
    private Map<BucketId, BucketState> buckets = Map.of();
    private ScheduledExecutorService scheduler;

    private record BucketId(String endpoint, String bucket) {
        Tags tags() {
            return Tags.of("endpoint", endpoint, "bucket", bucket);
        }
    }

    /** {@code incompleteUploads} is {@code null} when the backend does not say. */
    private record Usage(long objects, long bytes, long largest, Instant newest,
                         Map<String, Long> bytesByClass, Long incompleteUploads) {
    }

    /** {@code usage} is {@code null} until the bucket has been listed successfully once. */
    private record BucketState(String credentialId, Usage usage, boolean success) {
    }

    public BucketUsageCollector(MeterRegistry registry,
                                S3CredentialService credentialService,
                                S3CredentialAccessService accessService,
                                S3ClientFactory clientFactory,
                                Clock clock,
                                @Value("${app.metrics.enabled:false}") boolean metricsEnabled,
                                @Value("${app.metrics.bucket-usage:true}") boolean bucketUsage,
                                @Value("${app.metrics.scan-interval-minutes:60}") long intervalMinutes) {
        this.credentialService = credentialService;
        this.accessService = accessService;
        this.clientFactory = clientFactory;
        this.clock = clock;
        this.enabled = metricsEnabled && bucketUsage;
        this.intervalMinutes = Math.max(1, intervalMinutes);

        sizeBytes = gauge(registry, "s3webui.bucket.size", "bytes", "Total size of the current objects in a bucket");
        objects = gauge(registry, "s3webui.bucket.objects", null, "Number of current objects in a bucket");
        largestBytes = gauge(registry, "s3webui.bucket.largest.object", "bytes", "Size of the largest object");
        lastModified = gauge(registry, "s3webui.bucket.last.modified.timestamp", "seconds",
                "When the most recently written object was modified");
        incompleteUploads = gauge(registry, "s3webui.bucket.incomplete.uploads", null,
                "Multipart uploads that were started and never completed or aborted");
        storageClassBytes = gauge(registry, "s3webui.bucket.storage.class.size", "bytes",
                "Size of the objects in a bucket per storage class");
        scanSuccess = gauge(registry, "s3webui.bucket.scan.success", null,
                "1 when the last scan listed the bucket, 0 when it failed");
        keyUp = gauge(registry, "s3webui.s3.key.up", null, "1 when the S3 key could list its buckets");
        if (enabled) {
            Gauge.builder("s3webui.scan.last.completed.timestamp", lastScanCompleted, AtomicLong::get)
                    .baseUnit("seconds").description("When the last storage scan finished; 0 before the first")
                    .register(registry);
            Gauge.builder("s3webui.scan.duration", lastScanMillis, value -> value.get() / 1000.0)
                    .baseUnit("seconds").description("How long the last storage scan took")
                    .register(registry);
        }
    }

    private static MultiGauge gauge(MeterRegistry registry, String name, String unit, String description) {
        return MultiGauge.builder(name).baseUnit(unit).description(description).register(registry);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!enabled || scheduler != null) {
            return;
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "bucket-usage-scan");
            thread.setDaemon(true);
            return thread;
        });
        scheduler.scheduleWithFixedDelay(this::scan, INITIAL_DELAY_SECONDS,
                TimeUnit.MINUTES.toSeconds(intervalMinutes), TimeUnit.SECONDS);
    }

    @PreDestroy
    void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
    }

    /** Lists everything once and publishes the result. */
    synchronized void scan() {
        try {
            long started = System.nanoTime();
            Map<BucketId, BucketState> found = new LinkedHashMap<>();
            Map<String, Boolean> keys = new LinkedHashMap<>();
            Set<String> failedKeys = new HashSet<>();
            for (ResolvedCredential credential : credentials(keys, failedKeys)) {
                scanKey(credential, found, keys, failedKeys);
            }
            // Buckets only a failing key can reach keep their last values, marked as not scanned.
            buckets.forEach((id, state) -> {
                if (failedKeys.contains(state.credentialId())) {
                    found.putIfAbsent(id, new BucketState(state.credentialId(), state.usage(), false));
                }
            });
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            buckets = found;
            publish(keys);
            lastScanMillis.set(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
            lastScanCompleted.set(clock.instant().getEpochSecond());
        } catch (RuntimeException e) {
            log.warn("The storage usage scan failed", e);
        }
    }

    private List<ResolvedCredential> credentials(Map<String, Boolean> keys, Set<String> failedKeys) {
        List<ResolvedCredential> resolved = new ArrayList<>();
        if (accessService.hasEnvironmentCredential()) {
            resolved.add(accessService.resolveForBackground(ENV_CREDENTIAL_ID));
        }
        for (S3Credential credential : credentialService.listAll()) {
            if (!credential.isEnabled()) {
                continue;
            }
            String id = String.valueOf(credential.getId());
            try {
                resolved.add(accessService.resolveForBackground(id));
            } catch (RuntimeException e) {
                keys.put(credential.getName(), false);
                failedKeys.add(id);
                log.warn("Storage scan: S3 key '{}' cannot be used: {}", credential.getName(), e.getMessage());
            }
        }
        return resolved;
    }

    private void scanKey(ResolvedCredential credential, Map<BucketId, BucketState> found,
                         Map<String, Boolean> keys, Set<String> failedKeys) {
        EffectiveS3Settings settings = new EffectiveS3Settings(credential.accessKey(), credential.secretKey(),
                credential.endpointUrl(), credential.region(), credential.insecureSkipTlsVerify());
        String endpoint = endpointLabel(credential.endpointUrl());
        try (S3Client client = clientFactory.create(settings)) {
            List<String> names = client.listBuckets().buckets().stream().map(Bucket::name).toList();
            keys.put(credential.name(), true);
            for (String name : names) {
                BucketId id = new BucketId(endpoint, name);
                BucketState known = found.get(id);
                if (known != null && known.success()) {
                    continue;
                }
                try {
                    found.put(id, new BucketState(credential.id(), usageOf(client, name), true));
                } catch (SdkException | IllegalStateException e) {
                    BucketState previous = buckets.get(id);
                    found.put(id, new BucketState(credential.id(), previous == null ? null : previous.usage(), false));
                    log.debug("Storage scan: cannot list {} with key '{}': {}", name, credential.name(),
                            e.getMessage());
                }
            }
        } catch (RuntimeException e) {
            keys.put(credential.name(), false);
            failedKeys.add(credential.id());
            log.warn("Storage scan: S3 key '{}' cannot list its buckets: {}", credential.name(), e.getMessage());
        }
    }

    private static Usage usageOf(S3Client client, String bucket) {
        long count = 0;
        long bytes = 0;
        long largest = 0;
        Instant newest = null;
        Map<String, Long> byClass = new LinkedHashMap<>();
        Set<String> tokens = new HashSet<>();
        String token = null;
        do {
            if (Thread.currentThread().isInterrupted()) {
                throw new IllegalStateException("Scan interrupted");
            }
            ListObjectsV2Response page = client.listObjectsV2(ListObjectsV2Request.builder()
                    .bucket(bucket).continuationToken(token).build());
            for (S3Object object : page.contents()) {
                long size = object.size() == null ? 0 : object.size();
                count++;
                bytes += size;
                largest = Math.max(largest, size);
                if (object.lastModified() != null && (newest == null || object.lastModified().isAfter(newest))) {
                    newest = object.lastModified();
                }
                String storageClass = object.storageClassAsString();
                byClass.merge(storageClass == null || storageClass.isBlank() ? "STANDARD" : storageClass,
                        size, Long::sum);
            }
            token = Boolean.TRUE.equals(page.isTruncated()) ? page.nextContinuationToken() : null;
            if (token != null && !tokens.add(token)) {
                throw new IllegalStateException("The backend repeated a continuation token");
            }
        } while (token != null);
        return new Usage(count, bytes, largest, newest, byClass, incompleteUploadsOf(client, bucket));
    }

    private static Long incompleteUploadsOf(S3Client client, String bucket) {
        try {
            long count = 0;
            Set<String> markers = new HashSet<>();
            String keyMarker = null;
            String uploadMarker = null;
            while (true) {
                ListMultipartUploadsResponse page = client.listMultipartUploads(ListMultipartUploadsRequest.builder()
                        .bucket(bucket).keyMarker(keyMarker).uploadIdMarker(uploadMarker).build());
                count += page.uploads().size();
                keyMarker = page.nextKeyMarker();
                uploadMarker = page.nextUploadIdMarker();
                if (!Boolean.TRUE.equals(page.isTruncated()) || !markers.add(keyMarker + "\n" + uploadMarker)) {
                    return count;
                }
            }
        } catch (SdkException e) {
            return null;
        }
    }

    private void publish(Map<String, Boolean> keys) {
        List<MultiGauge.Row<?>> size = new ArrayList<>();
        List<MultiGauge.Row<?>> count = new ArrayList<>();
        List<MultiGauge.Row<?>> largest = new ArrayList<>();
        List<MultiGauge.Row<?>> modified = new ArrayList<>();
        List<MultiGauge.Row<?>> uploads = new ArrayList<>();
        List<MultiGauge.Row<?>> classes = new ArrayList<>();
        List<MultiGauge.Row<?>> success = new ArrayList<>();
        buckets.forEach((id, state) -> {
            success.add(MultiGauge.Row.of(id.tags(), state.success() ? 1 : 0));
            Usage usage = state.usage();
            if (usage == null) {
                return;
            }
            size.add(MultiGauge.Row.of(id.tags(), usage.bytes()));
            count.add(MultiGauge.Row.of(id.tags(), usage.objects()));
            largest.add(MultiGauge.Row.of(id.tags(), usage.largest()));
            if (usage.newest() != null) {
                modified.add(MultiGauge.Row.of(id.tags(), usage.newest().getEpochSecond()));
            }
            if (usage.incompleteUploads() != null) {
                uploads.add(MultiGauge.Row.of(id.tags(), usage.incompleteUploads()));
            }
            usage.bytesByClass().forEach((storageClass, bytes) ->
                    classes.add(MultiGauge.Row.of(id.tags().and("storage_class", storageClass), bytes)));
        });
        sizeBytes.register(size, true);
        objects.register(count, true);
        largestBytes.register(largest, true);
        lastModified.register(modified, true);
        incompleteUploads.register(uploads, true);
        storageClassBytes.register(classes, true);
        scanSuccess.register(success, true);

        List<MultiGauge.Row<?>> up = new ArrayList<>();
        keys.forEach((name, ok) -> up.add(MultiGauge.Row.of(Tags.of("key", name), ok ? 1 : 0)));
        keyUp.register(up, true);
    }

    /** Host and port only, so nothing else that may be part of the URL ends up in a label. */
    static String endpointLabel(String endpointUrl) {
        if (endpointUrl == null || endpointUrl.isBlank()) {
            return "aws";
        }
        try {
            URI uri = URI.create(endpointUrl.trim());
            if (uri.getHost() == null) {
                return "unknown";
            }
            return uri.getPort() < 0 ? uri.getHost() : uri.getHost() + ":" + uri.getPort();
        } catch (IllegalArgumentException e) {
            return "unknown";
        }
    }
}
