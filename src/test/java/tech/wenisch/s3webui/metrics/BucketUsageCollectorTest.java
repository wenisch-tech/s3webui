// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.metrics;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.Bucket;
import software.amazon.awssdk.services.s3.model.ListBucketsResponse;
import software.amazon.awssdk.services.s3.model.ListMultipartUploadsRequest;
import software.amazon.awssdk.services.s3.model.ListMultipartUploadsResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.MultipartUpload;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;
import tech.wenisch.s3webui.config.S3ClientFactory;
import tech.wenisch.s3webui.entity.S3Credential;
import tech.wenisch.s3webui.model.ResolvedCredential;
import tech.wenisch.s3webui.service.S3CredentialAccessService;
import tech.wenisch.s3webui.service.S3CredentialService;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BucketUsageCollectorTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final S3Client client = mock(S3Client.class);
    private BucketUsageCollector collector;

    @BeforeEach
    void setUp() {
        S3CredentialService credentials = mock(S3CredentialService.class);
        S3CredentialAccessService access = mock(S3CredentialAccessService.class);
        S3ClientFactory factory = mock(S3ClientFactory.class);
        // Two keys for the same endpoint: the bucket must be counted once.
        when(credentials.listAll()).thenReturn(List.of(
                S3Credential.builder().id(1L).name("one").enabled(true).build(),
                S3Credential.builder().id(2L).name("two").enabled(true).build(),
                S3Credential.builder().id(3L).name("off").enabled(false).build()));
        when(access.resolveForBackground(any())).thenAnswer(call -> new ResolvedCredential(call.getArgument(0),
                "1".equals(call.getArgument(0)) ? "one" : "two", "a", "s",
                "https://user:pw@storage.example:9000/path", "us-east-1", false));
        when(factory.create(any())).thenReturn(client);
        collector = new BucketUsageCollector(registry, credentials, access, factory,
                Clock.fixed(Instant.ofEpochSecond(1000), ZoneOffset.UTC), true, true, 60);

        when(client.listBuckets()).thenReturn(ListBucketsResponse.builder()
                .buckets(Bucket.builder().name("media").build()).build());
        when(client.listObjectsV2(any(ListObjectsV2Request.class))).thenReturn(
                page(true, "next", object(10, 100)),
                page(false, null, object(30, 200)));
        when(client.listMultipartUploads(any(ListMultipartUploadsRequest.class))).thenReturn(
                ListMultipartUploadsResponse.builder().uploads(MultipartUpload.builder().key("k").build()).build());
    }

    @Test
    void addsUpAllPagesOncePerBucket() {
        collector.scan();

        assertThat(value("s3webui.bucket.size")).isEqualTo(40);
        assertThat(value("s3webui.bucket.objects")).isEqualTo(2);
        assertThat(value("s3webui.bucket.largest.object")).isEqualTo(30);
        assertThat(value("s3webui.bucket.last.modified.timestamp")).isEqualTo(200);
        assertThat(value("s3webui.bucket.incomplete.uploads")).isEqualTo(1);
        assertThat(value("s3webui.bucket.scan.success")).isEqualTo(1);
        assertThat(registry.get("s3webui.bucket.size").gauges()).hasSize(1);
        assertThat(registry.get("s3webui.s3.key.up").gauges()).hasSize(2);
        assertThat(registry.get("s3webui.scan.last.completed.timestamp").gauge().value()).isEqualTo(1000);
    }

    @Test
    void aFailingScanKeepsTheLastValuesAndSaysSo() {
        collector.scan();
        when(client.listBuckets()).thenThrow(S3Exception.builder().message("denied").statusCode(403).build());

        collector.scan();

        assertThat(value("s3webui.bucket.size")).isEqualTo(40);
        assertThat(value("s3webui.bucket.scan.success")).isZero();
        assertThat(registry.get("s3webui.s3.key.up").tag("key", "one").gauge().value()).isZero();
    }

    @Test
    void aDeletedBucketDisappears() {
        collector.scan();
        when(client.listBuckets()).thenReturn(ListBucketsResponse.builder().build());

        collector.scan();

        assertThat(registry.find("s3webui.bucket.size").gauges()).isEmpty();
    }

    @Test
    void endpointLabelsCarryOnlyHostAndPort() {
        assertThat(BucketUsageCollector.endpointLabel("https://user:pw@storage.example:9000/x"))
                .isEqualTo("storage.example:9000");
        assertThat(BucketUsageCollector.endpointLabel("")).isEqualTo("aws");
        assertThat(BucketUsageCollector.endpointLabel("not a url")).isEqualTo("unknown");
    }

    private double value(String name) {
        return registry.get(name).tags("endpoint", "storage.example:9000", "bucket", "media").gauge().value();
    }

    private static S3Object object(long size, long modified) {
        return S3Object.builder().key("k" + size).size(size).lastModified(Instant.ofEpochSecond(modified)).build();
    }

    private static ListObjectsV2Response page(boolean truncated, String next, S3Object object) {
        return ListObjectsV2Response.builder().isTruncated(truncated).nextContinuationToken(next)
                .contents(object).build();
    }
}
