// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tech.wenisch.s3webui.model.S3CredentialView;
import tech.wenisch.s3webui.service.S3ConnectionSettingsService;
import tech.wenisch.s3webui.service.GlobalSearchService;

import java.util.List;
import java.util.Map;

/**
 * Drives the key picker shown after sign-in and the switcher in the navbar.
 */
@RestController
@RequestMapping("/api/s3/session")
@RequiredArgsConstructor
public class S3SessionController {

    private final S3ConnectionSettingsService s3ConnectionSettingsService;
    private GlobalSearchService globalSearchService;

    @Autowired
    void setGlobalSearchService(GlobalSearchService globalSearchService) {
        this.globalSearchService = globalSearchService;
    }

    @GetMapping
    public SessionStatusResponse getStatus() {
        return new SessionStatusResponse(
                s3ConnectionSettingsService.isSelectionRequired(),
                s3ConnectionSettingsService.getActiveCredentialId(),
                s3ConnectionSettingsService.getActiveCredentialName(),
                s3ConnectionSettingsService.isUserSuppliedCredentialsAllowed(),
                s3ConnectionSettingsService.areUsersAllowedToRevealKeys(),
                s3ConnectionSettingsService.listAvailableCredentials(),
                s3ConnectionSettingsService.listSearchableAccessKeys()
        );
    }

    @GetMapping("/credentials/{credentialId}/reveal")
    public ResponseEntity<S3ConnectionSettingsService.RevealedS3Credential> revealCredential(
            @PathVariable String credentialId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(s3ConnectionSettingsService.revealCredential(credentialId));
    }

    @PostMapping
    public ResponseEntity<Void> select(@RequestBody SelectionRequest request) {
        if (request.credentialId() != null && !request.credentialId().isBlank()) {
            s3ConnectionSettingsService.selectCredential(request.credentialId());
        } else {
            s3ConnectionSettingsService.selectOwnCredentials(
                    new S3ConnectionSettingsService.SubmittedS3Settings(
                            request.accessKey(),
                            request.secretKey(),
                            request.endpointUrl(),
                            request.region(),
                            Boolean.TRUE.equals(request.insecureSkipTlsVerify())));
        }
        if (globalSearchService != null) {
            globalSearchService.invalidate();
        }
        return ResponseEntity.ok().build();
    }

    // insecureSkipTlsVerify is boxed rather than primitive so a caller who omits it gets a sensible
    // default instead of a 500 - Jackson fails to bind null into a primitive record component.
    public record SelectionRequest(
            String credentialId,
            String accessKey,
            String secretKey,
            String endpointUrl,
            String region,
            Boolean insecureSkipTlsVerify
    ) {
    }

    public record SessionStatusResponse(
            boolean selectionRequired,
            String activeCredentialId,
            String activeCredentialName,
            boolean allowOwnCredentials,
            boolean allowUsersToRevealKeys,
            List<S3CredentialView> credentials,
            Map<String, String> accessKeys
    ) {
    }
}
