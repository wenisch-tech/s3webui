// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.controller;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.services.iam.model.IamException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import tech.wenisch.s3webui.service.iam.RustFsAdminException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void notImplementedS3ErrorsBecomeAFriendlyMessageWithTheProviderStatus() {
        S3Exception exception = (S3Exception) S3Exception.builder()
                .statusCode(501)
                .awsErrorDetails(AwsErrorDetails.builder()
                        .errorCode("NotImplemented")
                        .errorMessage("A header you provided implies functionality that is not implemented")
                        .build())
                .build();

        ResponseEntity<String> response = handler.handleS3Exception(exception);

        assertEquals(501, response.getStatusCode().value());
        assertTrue(response.getBody().contains("does not support this operation"),
                "expected a friendly explanation, got: " + response.getBody());
    }

    @Test
    void iamErrorsKeepTheirStatusAndMessageInsteadOfBecomingAFlat500() {
        IamException exception = (IamException) IamException.builder()
                .statusCode(404)
                .awsErrorDetails(AwsErrorDetails.builder()
                        .errorCode("NoSuchEntity")
                        .errorMessage("The user with name alice cannot be found.")
                        .build())
                .build();

        ResponseEntity<String> response = handler.handleAwsServiceException(exception);

        assertEquals(404, response.getStatusCode().value());
        assertEquals("The user with name alice cannot be found.", response.getBody());
    }

    @Test
    void aDisabledFeatureIsAConflictRatherThanAServerError() {
        var response = handler.handleIllegalState(
                new IllegalStateException("IAM management is disabled on this deployment"));

        assertEquals(409, response.getStatusCode().value());
        assertEquals("IAM management is disabled on this deployment", response.getBody().get("message"));
    }

    @Test
    void rustFsAdminErrorsKeepTheirStatusAndMessage() {
        var response = handler.handleRustFsAdminException(
                new RustFsAdminException(403, "AccessDenied", "access denied"));

        assertEquals(403, response.getStatusCode().value());
        assertEquals("access denied", response.getBody());
    }

    @Test
    void otherS3ErrorsKeepTheirOriginalMessage() {
        S3Exception exception = (S3Exception) S3Exception.builder()
                .statusCode(400)
                .awsErrorDetails(AwsErrorDetails.builder()
                        .errorCode("MalformedPolicy")
                        .errorMessage("Policy has invalid resource")
                        .build())
                .build();

        ResponseEntity<String> response = handler.handleS3Exception(exception);

        assertEquals(400, response.getStatusCode().value());
        assertEquals("Policy has invalid resource", response.getBody());
    }

    @Test
    void theAwsErrorCodeIsPassedOnInAHeader() {
        var exception = (software.amazon.awssdk.services.s3.model.S3Exception) software.amazon.awssdk.services.s3.model.S3Exception.builder()
                .statusCode(409)
                .awsErrorDetails(software.amazon.awssdk.awscore.exception.AwsErrorDetails.builder()
                        .errorCode("BucketNotEmpty").errorMessage("not empty").build())
                .build();

        var response = handler.handleS3Exception(exception);

        org.assertj.core.api.Assertions.assertThat(response.getHeaders().getFirst("X-S3-Error-Code")).isEqualTo("BucketNotEmpty");
        org.assertj.core.api.Assertions.assertThat(response.getBody()).isEqualTo("not empty");
    }
}
