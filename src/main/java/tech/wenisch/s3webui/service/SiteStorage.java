// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.S3Client;
import tech.wenisch.s3webui.config.S3ClientFactory;
import tech.wenisch.s3webui.model.ResolvedCredential;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * S3 clients for website visitors, who have no session and so no request-scoped client. One client per
 * key, replaced when the key changes; a disabled or deleted key stops working at once.
 */
@Service
@RequiredArgsConstructor
public class SiteStorage {

    private record Connection(ResolvedCredential credential, S3Client client) {
    }

    private final S3CredentialAccessService credentials;
    private final S3ClientFactory factory;
    private final Map<String, Connection> connections = new ConcurrentHashMap<>();

    public S3Client client(String credentialId) {
        ResolvedCredential credential = credentials.resolveForBackground(credentialId);
        return connections.compute(credentialId, (id, current) -> {
            if (current != null && current.credential().equals(credential)) {
                return current;
            }
            if (current != null) {
                current.client().close();
            }
            return new Connection(credential, factory.create(new S3ConnectionSettingsService.EffectiveS3Settings(
                    credential.accessKey(), credential.secretKey(), credential.endpointUrl(),
                    credential.region(), credential.insecureSkipTlsVerify())));
        }).client();
    }

    @PreDestroy
    void close() {
        connections.values().forEach(connection -> connection.client().close());
    }
}
