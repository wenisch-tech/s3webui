// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.metrics;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MultiGauge;
import io.micrometer.core.instrument.Tags;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.InteractiveAuthenticationSuccessEvent;
import org.springframework.stereotype.Component;
import tech.wenisch.s3webui.entity.UserRole;
import tech.wenisch.s3webui.model.MigrationStatus;
import tech.wenisch.s3webui.model.TrustedCertificateView;
import tech.wenisch.s3webui.repository.AppUserRepository;
import tech.wenisch.s3webui.repository.MigrationJobRepository;
import tech.wenisch.s3webui.repository.S3CredentialRepository;
import tech.wenisch.s3webui.service.TrustedCertificateService;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * What the application itself is doing: sign-ins, configured keys and users, migration jobs and
 * certificate expiry. Database values are refreshed on an interval so a scrape runs no queries.
 *
 * <p>No metric carries a user name: labels stay few and nothing personal leaves the application.
 */
@Slf4j
@Component
public class ApplicationMetrics {

    private static final long REFRESH_SECONDS = 60;

    private final MeterRegistry registry;
    private final AppUserRepository users;
    private final S3CredentialRepository credentials;
    private final MigrationJobRepository migrations;
    private final TrustedCertificateService certificates;
    private final boolean enabled;

    private final MultiGauge userCounts;
    private final MultiGauge keyCounts;
    private final MultiGauge migrationCounts;
    private final MultiGauge certificateExpiry;
    private ScheduledExecutorService scheduler;

    public ApplicationMetrics(MeterRegistry registry,
                              AppUserRepository users,
                              S3CredentialRepository credentials,
                              MigrationJobRepository migrations,
                              TrustedCertificateService certificates,
                              ObjectProvider<BuildProperties> buildProperties,
                              @Value("${app.metrics.enabled:false}") boolean enabled) {
        this.registry = registry;
        this.users = users;
        this.credentials = credentials;
        this.migrations = migrations;
        this.certificates = certificates;
        this.enabled = enabled;

        BuildProperties build = buildProperties.getIfAvailable();
        Gauge.builder("s3webui.build.info", () -> 1)
                .tag("version", build == null ? "dev" : build.getVersion())
                .description("Always 1; the version is in the label")
                .register(registry);
        userCounts = MultiGauge.builder("s3webui.users").description("User accounts by role").register(registry);
        keyCounts = MultiGauge.builder("s3webui.s3.keys").description("Stored S3 keys").register(registry);
        migrationCounts = MultiGauge.builder("s3webui.migration.jobs")
                .description("Migration jobs the database currently holds, by status").register(registry);
        certificateExpiry = MultiGauge.builder("s3webui.trusted.certificate.expiry.timestamp").baseUnit("seconds")
                .description("When an additionally trusted certificate expires").register(registry);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!enabled || scheduler != null) {
            return;
        }
        refresh();
        scheduler = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "application-metrics");
            thread.setDaemon(true);
            return thread;
        });
        scheduler.scheduleWithFixedDelay(this::refresh, REFRESH_SECONDS, REFRESH_SECONDS, TimeUnit.SECONDS);
    }

    @PreDestroy
    void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
    }

    void refresh() {
        try {
            List<MultiGauge.Row<?>> roles = new ArrayList<>();
            var accounts = users.findAll();
            for (UserRole role : UserRole.values()) {
                roles.add(MultiGauge.Row.of(Tags.of("role", role.name()),
                        accounts.stream().filter(user -> user.getRole() == role).count()));
            }
            userCounts.register(roles, true);

            var stored = credentials.findAll();
            long on = stored.stream().filter(credential -> credential.isEnabled()).count();
            keyCounts.register(List.of(
                    MultiGauge.Row.of(Tags.of("enabled", "true"), on),
                    MultiGauge.Row.of(Tags.of("enabled", "false"), stored.size() - on)), true);

            List<MultiGauge.Row<?>> jobs = new ArrayList<>();
            for (MigrationStatus status : MigrationStatus.values()) {
                jobs.add(MultiGauge.Row.of(Tags.of("status", status.name()), migrations.countByStatus(status)));
            }
            migrationCounts.register(jobs, true);

            List<MultiGauge.Row<?>> expiry = new ArrayList<>();
            for (TrustedCertificateView certificate : certificates.list().certificates()) {
                expiry.add(MultiGauge.Row.of(Tags.of(
                                "name", certificate.name(),
                                "source", certificate.source().toLowerCase(Locale.ROOT),
                                "fingerprint", certificate.fingerprint().replace(":", "").substring(0, 16)),
                        certificate.notAfter().getEpochSecond()));
            }
            certificateExpiry.register(expiry, true);
        } catch (RuntimeException e) {
            log.warn("Could not refresh the application metrics: {}", e.getMessage());
        }
    }

    @EventListener
    public void signedIn(InteractiveAuthenticationSuccessEvent event) {
        countLogin("success");
    }

    @EventListener
    public void signInFailed(AbstractAuthenticationFailureEvent event) {
        countLogin("failure");
    }

    private void countLogin(String outcome) {
        registry.counter("s3webui.logins", "outcome", outcome).increment();
    }
}
