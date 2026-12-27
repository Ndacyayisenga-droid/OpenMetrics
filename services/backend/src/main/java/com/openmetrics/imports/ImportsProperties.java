package com.openmetrics.imports;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of imports ({@code openmetrics.imports}).
 *
 * @param uploadValidity how long an upload link works; an import whose file was not uploaded by then is cancelled by
 *     the cleanup
 * @param maxFileBytes the largest file
 * @param maxRows the most rows of a file
 * @param maxOpenPerOrganization the most imports an organization has awaiting their upload, queued or running
 * @param batchRows rows written to the staging table at once
 * @param cleanupInterval how often abandoned uploads are cancelled
 */
@ConfigurationProperties("openmetrics.imports")
public record ImportsProperties(
        @DefaultValue("1h") Duration uploadValidity,
        @DefaultValue("536870912") long maxFileBytes,
        @DefaultValue("10000000") long maxRows,
        @DefaultValue("1") int maxOpenPerOrganization,
        @DefaultValue("10000") int batchRows,
        @DefaultValue("1h") Duration cleanupInterval) {

    /** Checks the settings. */
    public ImportsProperties {
        if (uploadValidity.compareTo(Duration.ofMinutes(1)) < 0 || uploadValidity.compareTo(Duration.ofDays(7)) > 0) {
            throw new IllegalArgumentException("openmetrics.imports.upload-validity must be between 1 minute and 7 days");
        }
        if (maxFileBytes < 1 || maxRows < 1 || maxOpenPerOrganization < 1 || batchRows < 1) {
            throw new IllegalArgumentException("openmetrics.imports limits must be at least 1");
        }
        if (cleanupInterval.isNegative() || cleanupInterval.isZero()) {
            throw new IllegalArgumentException("openmetrics.imports.cleanup-interval must be positive");
        }
    }
}
