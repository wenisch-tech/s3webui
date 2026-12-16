// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tech.wenisch.s3webui.entity.TrustedCertificate;
import tech.wenisch.s3webui.service.AuditHistoryService;
import tech.wenisch.s3webui.service.AuthenticationIdentity;
import tech.wenisch.s3webui.service.TrustedCertificateService;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

/** Trusted certificates in the settings panel. Locked to {@code ROLE_ADMIN} by {@code SecurityConfig}. */
@RestController
@RequestMapping("/api/admin/certificates")
@RequiredArgsConstructor
public class TrustedCertificateApiController {

    private final TrustedCertificateService certificateService;
    private final AuditHistoryService auditHistoryService;

    /** Either {@code pem} text or {@code data}, the base64 of a PEM or DER file. */
    public record AddRequest(String name, String pem, String data) {
    }

    public record AddResponse(List<String> added) {
    }

    @GetMapping
    public TrustedCertificateService.Listing list() {
        return certificateService.list();
    }

    @PostMapping
    public AddResponse add(@RequestBody AddRequest request, Authentication authentication) {
        List<TrustedCertificate> added = certificateService.add(
                request.name(), contentOf(request), AuthenticationIdentity.emailOf(authentication));
        added.forEach(certificate -> record(authentication, "CREATE", certificate, "Added trusted certificate"));
        return new AddResponse(added.stream().map(TrustedCertificate::getName).toList());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> remove(@PathVariable Long id, Authentication authentication) {
        record(authentication, "DELETE", certificateService.remove(id), "Removed trusted certificate");
        return ResponseEntity.noContent().build();
    }

    private static byte[] contentOf(AddRequest request) {
        if (request.data() != null && !request.data().isBlank()) {
            return Base64.getDecoder().decode(request.data());
        }
        return request.pem() == null ? new byte[0] : request.pem().getBytes(StandardCharsets.UTF_8);
    }

    private void record(Authentication authentication, String action, TrustedCertificate certificate, String detail) {
        auditHistoryService.record(authentication == null ? null : authentication.getName(), action,
                "CERTIFICATE", null, certificate.getName(), detail + " " + certificate.getFingerprint());
    }
}
