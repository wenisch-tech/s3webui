// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.wenisch.s3webui.entity.AuditLogEntry;
import tech.wenisch.s3webui.model.AuditEvent;
import tech.wenisch.s3webui.repository.AuditLogEntryRepository;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Records what users do with their S3 session, persisted so history survives a restart.
 *
 * <p>Because every user browses with their own key, history is scoped: administrators see every
 * entry, everyone else sees only their own.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditHistoryService {

    private static final int MAX_EVENTS = 1000;
    private static final String ADMIN_AUTHORITY = "ROLE_ADMIN";

    private static final Pattern BATCH_ID = Pattern.compile("[A-Za-z0-9-]{1,64}");

    /** Upload batches whose entry is still being added to; the oldest are forgotten. */
    private final Map<String, UploadBatch> uploadBatches = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, UploadBatch> eldest) {
            return size() > MAX_EVENTS;
        }
    };

    private final AuditLogEntryRepository auditLogEntryRepository;
    private final S3ConnectionSettingsService s3ConnectionSettingsService;
    private final MeterRegistry meterRegistry;

    @Transactional
    public void record(String user, String action, String resourceType, String bucket, String key, String details) {
        auditLogEntryRepository.save(AuditLogEntry.builder()
                .timestamp(Instant.now())
                .userEmail(resolveActor(user))
                .credentialName(s3ConnectionSettingsService.getActiveCredentialName())
                .action(action)
                .resourceType(resourceType)
                .bucket(bucket)
                .objectKey(key)
                .details(details)
                .build());

        count(action, resourceType, details);
        trimHistory();
    }

    /**
     * Records an event for a known actor and key, for work that runs off the request thread (such as a
     * migration) where neither the security context nor the session selection is available.
     */
    @Transactional
    public void recordFor(String actor, String credentialName, String action, String resourceType,
                          String bucket, String key, String details) {
        auditLogEntryRepository.save(AuditLogEntry.builder()
                .timestamp(Instant.now())
                .userEmail(actor == null || actor.isBlank() ? "anonymous" : actor)
                .credentialName(credentialName)
                .action(action)
                .resourceType(resourceType)
                .bucket(bucket)
                .objectKey(key)
                .details(details)
                .build());

        count(action, resourceType, details);
        trimHistory();
    }

    /**
     * Records one uploaded file, or with {@code error} one that failed. Files that carry the same batch id
     * share a single entry, so a large upload does not push everything else out of the history. The server
     * does the counting, and a batch is tied to the user, key and bucket.
     *
     * <p>Not transactional on purpose: every save has to be committed before the next file reads it.
     */
    public synchronized void recordUpload(String user, String bucket, String key, String batchId, String error) {
        if (batchId == null || !BATCH_ID.matcher(batchId).matches()) {
            record(user, "CREATE", "OBJECT", bucket, key, error == null ? "Uploaded object" : "Failed: " + error);
            return;
        }
        String actor = resolveActor(user);
        String credential = s3ConnectionSettingsService.getActiveCredentialName();
        String id = String.join("\n", actor, String.valueOf(credential), bucket, batchId);
        UploadBatch batch = uploadBatches.computeIfAbsent(id, unused -> new UploadBatch());
        batch.add(key, error);

        AuditLogEntry entry = batch.entryId == null ? null
                : auditLogEntryRepository.findById(batch.entryId).orElse(null);
        boolean created = entry == null;
        if (created) {
            entry = AuditLogEntry.builder()
                    .timestamp(Instant.now())
                    .userEmail(actor)
                    .credentialName(credential)
                    .action("CREATE")
                    .resourceType("OBJECT")
                    .bucket(bucket)
                    .build();
        }
        entry.setObjectKey(batch.key());
        entry.setDetails(batch.details());
        batch.entryId = auditLogEntryRepository.save(entry).getId();

        count("CREATE", "OBJECT", error == null ? "Uploaded object" : "Failed");
        if (created) {
            trimHistory();
        }
    }

    /** What one upload batch has done so far. */
    private static final class UploadBatch {

        private Long entryId;
        private int uploaded;
        private int failed;
        private String onlyKey;
        private String folder;
        private String firstError;

        void add(String key, String error) {
            if (error == null) {
                uploaded++;
            } else {
                failed++;
                if (firstError == null) {
                    firstError = key + ": " + error;
                }
            }
            onlyKey = uploaded + failed == 1 ? key : null;
            String parent = key.substring(0, key.lastIndexOf('/') + 1);
            if (folder == null) {
                folder = parent;
            }
            while (!parent.startsWith(folder)) {
                folder = folder.substring(0, folder.lastIndexOf('/', folder.length() - 2) + 1);
            }
        }

        /** The file itself, or for several the folder they all went below. */
        String key() {
            if (onlyKey != null) {
                return onlyKey;
            }
            return folder.isEmpty() ? null : folder;
        }

        String details() {
            String text = uploaded == 0
                    ? "Failed: " + files(failed) + " could not be uploaded"
                    : "Uploaded " + files(uploaded) + (failed > 0 ? ", " + failed + " failed" : "");
            if (firstError != null) {
                text += " (first: " + firstError + ")";
            }
            // The column is limited.
            return text.length() > 2000 ? text.substring(0, 2000) : text;
        }

        private static String files(int count) {
            return count + (count == 1 ? " file" : " files");
        }
    }

    /** History visible to the current user, newest first. */
    @Transactional(readOnly = true)
    public List<AuditEvent> list() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        PageRequest page = PageRequest.of(0, MAX_EVENTS);

        List<AuditLogEntry> entries = isAdmin(authentication)
                ? auditLogEntryRepository.findAllByOrderByIdDesc(page)
                : auditLogEntryRepository.findByUserEmailIgnoreCaseOrderByIdDesc(currentActor(authentication), page);

        return entries.stream().map(AuditHistoryService::toEvent).toList();
    }

    /** The audited actions double as the usage counters; names of users and objects stay out of them. */
    private void count(String action, String resourceType, String details) {
        meterRegistry.counter("s3webui.actions",
                "action", String.valueOf(action),
                "resource", String.valueOf(resourceType),
                "outcome", details != null && details.startsWith("Failed") ? "failure" : "success").increment();
    }

    private void trimHistory() {
        List<Long> newest = auditLogEntryRepository.findIdsNewestFirst(PageRequest.of(0, MAX_EVENTS));
        if (newest.size() == MAX_EVENTS) {
            auditLogEntryRepository.deleteByIdLessThan(newest.get(newest.size() - 1));
        }
    }

    private static AuditEvent toEvent(AuditLogEntry entry) {
        return AuditEvent.builder()
                .timestamp(entry.getTimestamp())
                .user(entry.getUserEmail())
                .credential(entry.getCredentialName())
                .action(entry.getAction())
                .resourceType(entry.getResourceType())
                .bucket(entry.getBucket())
                .key(entry.getObjectKey())
                .details(entry.getDetails())
                .build();
    }

    private static boolean isAdmin(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(ADMIN_AUTHORITY::equals);
    }

    private static String currentActor(Authentication authentication) {
        String email = AuthenticationIdentity.emailOf(authentication);
        if (email != null) {
            return email;
        }
        return authentication == null ? "anonymous" : authentication.getName();
    }

    private String resolveActor(String user) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String email = AuthenticationIdentity.emailOf(authentication);
        if (email != null) {
            return email;
        }
        if (user == null || user.isBlank() || "anonymousUser".equalsIgnoreCase(user)) {
            return "anonymous";
        }
        return user;
    }
}
