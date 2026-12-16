// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import tech.wenisch.s3webui.config.IamProperties;
import tech.wenisch.s3webui.entity.S3Credential;
import tech.wenisch.s3webui.model.iam.IamAccessKey;
import tech.wenisch.s3webui.model.iam.IamCapabilities;
import tech.wenisch.s3webui.repository.S3CredentialRepository;
import tech.wenisch.s3webui.service.iam.IamProvider;

import java.util.List;
import java.util.Optional;
import tech.wenisch.s3webui.model.iam.IamAccessKeySummary;
import tech.wenisch.s3webui.model.iam.IamUser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IamServiceTest {

    private final IamProperties properties = new IamProperties();
    private final IamProvider provider = mock(IamProvider.class);
    private final S3CredentialService credentialService = mock(S3CredentialService.class);
    private final S3CredentialRepository credentialRepository = mock(S3CredentialRepository.class);
    private final S3ConnectionSettingsService settingsService = mock(S3ConnectionSettingsService.class);

    @SuppressWarnings("unchecked")
    private final ObjectProvider<IamProvider> providerSource = mock(ObjectProvider.class);

    private IamService newService() {
        return new IamService(properties, providerSource, credentialService, credentialRepository, settingsService);
    }

    private void enable() {
        properties.setEnabled(true);
        when(providerSource.getIfAvailable()).thenReturn(provider);
    }

    private void withSettings(String endpoint, String region) {
        when(settingsService.getEffectiveSettingsOrThrow()).thenReturn(
                new S3ConnectionSettingsService.EffectiveS3Settings("admin", "admin-secret", endpoint, region, false));
        when(credentialService.create(any(), any())).thenAnswer(invocation -> {
            var form = (S3CredentialService.CredentialForm) invocation.getArgument(0);
            var credential = new S3Credential();
            credential.setId(7L);
            credential.setName(form.name());
            return credential;
        });
    }

    @Test
    void aNewUsersKeyIsStoredAsAnUngrantedS3Key() {
        enable();
        withSettings("https://minio.example.com", "eu-central-1");
        when(provider.createUser("alice"))
                .thenReturn(new IamAccessKey("alice", "AKIA1", "s3cr3t"));
        when(credentialRepository.findByNameIgnoreCase(any())).thenReturn(Optional.empty());

        var stored = newService().createUserAndStoreKey("alice", "admin@example.com");

        ArgumentCaptor<S3CredentialService.CredentialForm> captor =
                ArgumentCaptor.forClass(S3CredentialService.CredentialForm.class);
        verify(credentialService).create(captor.capture(), eq("admin@example.com"));
        var form = captor.getValue();

        assertEquals("IAM: alice", form.name());
        assertEquals("https://minio.example.com", form.endpointUrl());
        assertEquals("eu-central-1", form.region());
        assertEquals("AKIA1", form.accessKey());
        assertEquals("s3cr3t", form.secretKey());
        assertTrue(form.enabled());
        assertTrue(form.grants().isEmpty(), "a new IAM key must not be granted to anyone yet");

        assertEquals("AKIA1", stored.accessKeyId());
        assertEquals(7L, stored.credentialId());
        assertEquals("s3cr3t", stored.secretAccessKey());
    }

    @Test
    void aClashingKeyNameIsSuffixedRatherThanRejected() {
        enable();
        withSettings("https://minio.example.com", "us-east-1");
        when(provider.createAccessKey("alice")).thenReturn(new IamAccessKey("alice", "AKIA2", "x"));
        when(credentialRepository.findByNameIgnoreCase("IAM: alice"))
                .thenReturn(Optional.of(new S3Credential()));
        when(credentialRepository.findByNameIgnoreCase("IAM: alice (2)")).thenReturn(Optional.empty());

        newService().createAccessKeyAndStore("alice", "admin@example.com");

        ArgumentCaptor<S3CredentialService.CredentialForm> captor =
                ArgumentCaptor.forClass(S3CredentialService.CredentialForm.class);
        verify(credentialService).create(captor.capture(), any());
        assertEquals("IAM: alice (2)", captor.getValue().name());
    }

    @Test
    void aSessionAgainstRealAwsGetsTheRegionalS3Endpoint() {
        enable();
        withSettings("", "eu-west-1");
        when(provider.createUser("bob")).thenReturn(new IamAccessKey("bob", "AKIA3", "y"));
        when(credentialRepository.findByNameIgnoreCase(any())).thenReturn(Optional.empty());

        newService().createUserAndStoreKey("bob", "admin@example.com");

        ArgumentCaptor<S3CredentialService.CredentialForm> captor =
                ArgumentCaptor.forClass(S3CredentialService.CredentialForm.class);
        verify(credentialService).create(captor.capture(), any());
        assertEquals("https://s3.eu-west-1.amazonaws.com", captor.getValue().endpointUrl());
    }

    @Test
    void theFeatureReportsUnavailableWhenTheFlagIsOff() {
        properties.setEnabled(false);

        var capabilities = newService().capabilities();

        assertFalse(capabilities.available());
        assertTrue(capabilities.reason().contains("disabled"));
        verify(providerSource, never()).getIfAvailable();
    }

    @Test
    void theFeatureReportsUnavailableWhenTheEndpointRejectsIamCalls() {
        enable();
        when(provider.capabilities()).thenThrow(new RuntimeException("NotImplemented"));

        var capabilities = newService().capabilities();

        assertFalse(capabilities.available());
        assertTrue(capabilities.reason().contains("NotImplemented"));
    }

    @Test
    void perFeatureCapabilitiesComeStraightFromTheProvider() {
        enable();
        when(provider.capabilities()).thenReturn(
                new IamCapabilities(true, "IAM API", null, true, true, false, true));

        var capabilities = newService().capabilities();

        assertTrue(capabilities.available());
        assertTrue(capabilities.groups());
        assertFalse(capabilities.managedPolicies(), "Ceph has no standalone policies");
        assertTrue(capabilities.inlinePolicies());
    }

    @Test
    void callingTheProviderWhileDisabledFailsLoudly() {
        properties.setEnabled(false);

        assertThrows(IllegalStateException.class, () -> newService().provider());
    }

    @Test
    void storedKeysResolveToTheIamUserThatOwnsThem() {
        enable();
        when(provider.listUsers()).thenReturn(List.of(
                new IamUser("alice", "arn:aws:iam::1:user/alice", null),
                new IamUser("bob", null, null),
                new IamUser("broken", null, null)));
        when(provider.listAccessKeys("alice")).thenReturn(List.of(
                new IamAccessKeySummary("AKIAALICE", "Active", null, true, false)));
        when(provider.listAccessKeys("bob")).thenReturn(List.of(
                new IamAccessKeySummary("bob", "Active", null, true, false)));
        when(provider.listAccessKeys("broken")).thenThrow(new IllegalStateException("denied"));
        when(credentialRepository.findAllByOrderByNameAsc()).thenReturn(List.of(
                credential(1L, "Import job", "AKIAALICE"),
                credential(2L, "Root", "ROOTKEY"),
                credential(3L, "IAM: bob", "bob")));

        var principals = newService().storedKeyPrincipals();

        assertEquals(List.of(
                new IamService.StoredKeyPrincipal(1L, "Import job", "AKIAALICE", "alice", "arn:aws:iam::1:user/alice"),
                new IamService.StoredKeyPrincipal(3L, "IAM: bob", "bob", "bob", "arn:aws:iam:::user/bob")),
                principals);
    }

    private static S3Credential credential(Long id, String name, String accessKey) {
        var credential = new S3Credential();
        credential.setId(id);
        credential.setName(name);
        credential.setAccessKey(accessKey);
        return credential;
    }
}
