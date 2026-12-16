// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tech.wenisch.s3webui.entity.AuditLogEntry;
import tech.wenisch.s3webui.repository.AuditLogEntryRepository;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** Against a real database: files of a batch arrive on separate threads and each must see the last save. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:audit-batch-test;DB_CLOSE_DELAY=-1",
        "spring.flyway.enabled=false",
        "app.encryption-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
})
class AuditUploadBatchTest {

    @Autowired
    private AuditHistoryService history;

    @Autowired
    private AuditLogEntryRepository repository;

    @MockitoBean
    private S3ConnectionSettingsService connections;

    @Test
    void filesOfOneBatchShareOneEntryEvenWhenTheyArriveTogether() {
        repository.deleteAll();
        when(connections.getActiveCredentialName()).thenReturn("key");

        IntStream.range(0, 50).parallel()
                .forEach(i -> history.recordUpload("a@b.c", "bucket", "in/sub" + i % 2 + "/f" + i, "batch-1", null));
        history.recordUpload("a@b.c", "bucket", "in/broken", "batch-1", "denied");

        List<AuditLogEntry> entries = repository.findAll();
        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).getObjectKey()).isEqualTo("in/");
        assertThat(entries.get(0).getDetails()).isEqualTo("Uploaded 50 files, 1 failed (first: in/broken: denied)");
    }

    @Test
    void anotherUserOrNoBatchIdGetsAnEntryOfItsOwn() {
        repository.deleteAll();

        history.recordUpload("a@b.c", "bucket", "one", "batch-2", null);
        history.recordUpload("x@y.z", "bucket", "two", "batch-2", null);
        history.recordUpload("a@b.c", "bucket", "three", null, null);
        history.recordUpload("a@b.c", "bucket", "four", "not a valid id", "denied");

        assertThat(repository.findAll()).extracting(AuditLogEntry::getDetails)
                .containsExactly("Uploaded 1 file", "Uploaded 1 file", "Uploaded object", "Failed: denied");
    }
}
