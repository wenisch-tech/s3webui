// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import tech.wenisch.s3webui.service.DuplicateBucketException;
import tech.wenisch.s3webui.service.JobNotFoundException;
import tech.wenisch.s3webui.service.SiteNotFoundException;
import tech.wenisch.s3webui.service.MissingS3ConfigurationException;
import tech.wenisch.s3webui.service.SecretDecryptionException;
import tech.wenisch.s3webui.service.iam.RustFsAdminException;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.util.Map;

@RestControllerAdvice
public class ApiExceptionHandler {

    static final String ERROR_CODE_HEADER = "X-S3-Error-Code";

    @ExceptionHandler(MissingS3ConfigurationException.class)
    public ResponseEntity<Map<String, String>> handleMissingS3Configuration(MissingS3ConfigurationException exception) {
        return ResponseEntity.status(428).body(Map.of("message", exception.getMessage()));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, String>> handleAccessDenied(AccessDeniedException exception) {
        return ResponseEntity.status(403).body(Map.of("message", resolveMessage(exception)));
    }

    @ExceptionHandler(JobNotFoundException.class)
    public ResponseEntity<Map<String, String>> handleJobNotFound(JobNotFoundException exception) {
        return ResponseEntity.status(404).body(Map.of("message", resolveMessage(exception)));
    }

    @ExceptionHandler(SiteNotFoundException.class)
    public ResponseEntity<Map<String, String>> handleSiteNotFound(SiteNotFoundException exception) {
        return ResponseEntity.status(404).body(Map.of("message", resolveMessage(exception)));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleIllegalArgument(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(Map.of("message", resolveMessage(exception)));
    }

    @ExceptionHandler(SecretDecryptionException.class)
    public ResponseEntity<Map<String, String>> handleSecretDecryption(SecretDecryptionException exception) {
        return ResponseEntity.status(500).body(Map.of("message", resolveMessage(exception)));
    }

    @ExceptionHandler(DuplicateBucketException.class)
    public ResponseEntity<Map<String, String>> handleDuplicateBucket(DuplicateBucketException exception) {
        return ResponseEntity.status(409).body(Map.of("message", resolveMessage(exception)));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> handleIllegalState(IllegalStateException exception) {
        return ResponseEntity.status(409).body(Map.of("message", resolveMessage(exception)));
    }

    @ExceptionHandler(S3Exception.class)
    public ResponseEntity<String> handleS3Exception(S3Exception exception) {
        int status = exception.statusCode() > 0 ? exception.statusCode() : 500;
        return withErrorCode(exception, status);
    }

    /**
     * Catches the non-S3 AWS services - IAM in particular, whose exceptions do not extend
     * {@code S3Exception} and would otherwise degrade to a flat 500. The more specific
     * {@code S3Exception} handler above still wins for S3.
     */
    @ExceptionHandler(AwsServiceException.class)
    public ResponseEntity<String> handleAwsServiceException(AwsServiceException exception) {
        int status = exception.statusCode() > 0 ? exception.statusCode() : 500;
        return withErrorCode(exception, status);
    }

    @ExceptionHandler(RustFsAdminException.class)
    public ResponseEntity<String> handleRustFsAdminException(RustFsAdminException exception) {
        int status = exception.statusCode() > 0 ? exception.statusCode() : 500;
        return ResponseEntity.status(status).body(resolveMessage(exception));
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<String> handleRuntimeException(RuntimeException exception) {
        return ResponseEntity.status(500).body(resolveMessage(exception));
    }

    /** The AWS error code travels in a header, so the UI can explain it without changing the body. */
    private ResponseEntity<String> withErrorCode(AwsServiceException exception, int status) {
        var response = ResponseEntity.status(status);
        if (exception.awsErrorDetails() != null && exception.awsErrorDetails().errorCode() != null) {
            response.header(ERROR_CODE_HEADER, exception.awsErrorDetails().errorCode());
        }
        return response.body(resolveMessage(exception));
    }

    private String resolveMessage(Throwable throwable) {
        if (throwable instanceof AwsServiceException awsEx && awsEx.awsErrorDetails() != null) {
            if ("NotImplemented".equals(awsEx.awsErrorDetails().errorCode())) {
                return "This S3 provider does not support this operation. Some S3-compatible servers "
                        + "(for example older MinIO releases) do not implement the bucket policy, CORS, versioning or lifecycle APIs.";
            }
            String errorMessage = awsEx.awsErrorDetails().errorMessage();
            if (errorMessage != null && !errorMessage.isBlank()) {
                return errorMessage;
            }
        }

        String message = throwable.getMessage();
        if (message != null && !message.isBlank()) {
            return message;
        }

        Throwable cause = throwable.getCause();
        if (cause != null && cause != throwable && cause.getMessage() != null && !cause.getMessage().isBlank()) {
            return cause.getMessage();
        }

        return throwable.getClass().getSimpleName();
    }
}
