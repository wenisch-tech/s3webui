// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

import org.junit.jupiter.api.Test;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;
import tech.wenisch.s3webui.service.S3ConnectionSettingsService.EffectiveS3Settings;

import java.time.Clock;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class KeyPermissionServiceTest {

    private final S3Client s3 = mock(S3Client.class);
    private final S3ConnectionSettingsService connections = mock(S3ConnectionSettingsService.class);
    private final KeyPermissionService service;

    KeyPermissionServiceTest() {
        when(connections.getEffectiveSettingsOrThrow())
                .thenReturn(new EffectiveS3Settings("a", "s", "http://s3", "us-east-1", false));
        service = new KeyPermissionService(connections, settings -> s3, Clock.systemUTC());
    }

    private static S3Exception error(int status, String code) {
        return (S3Exception) S3Exception.builder().statusCode(status)
                .awsErrorDetails(AwsErrorDetails.builder().errorCode(code).build()).build();
    }

    @SuppressWarnings("unchecked")
    private void uploadFails(S3Exception failure) {
        when(s3.putObject(any(Consumer.class), any(RequestBody.class))).thenThrow(failure);
    }

    @Test
    void onlyAccessDeniedDisablesUploading() {
        uploadFails(error(403, "AccessDenied"));
        assertThat(service.denied("b", "")).containsExactly("write");

        service.invalidate();
        uploadFails(error(400, "BadDigest"));
        assertThat(service.denied("b", "")).isEmpty();
    }

    @Test
    void remembersRefusalsForTheFolderOrTheWholeBucket() {
        uploadFails(error(400, "BadDigest"));
        service.learn(error(403, "AccessDenied"), "delete", "b", "docs/");
        service.learn(error(403, "AccessDenied"), "cors-write", "b", "");
        service.learn(error(500, "InternalError"), "delete-bucket", "b", "");

        assertThat(service.denied("b", "docs/")).containsExactly("cors-write", "delete");
        assertThat(service.denied("b", "")).containsExactly("cors-write");

        service.invalidate();
        assertThat(service.denied("b", "docs/")).isEmpty();
    }
}
