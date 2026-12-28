package com.openmetrics.identity;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The terms of service users must accept, bound from {@code openmetrics.terms} (environment variable
 * {@code OPENMETRICS_TERMS_VERSION}). See docs/legal/README.md.
 *
 * @param version the current version, as published with the terms (for example their date), or {@code null} while
 *     the service requires none: until counsel has approved the texts (#401), and in development
 */
@ConfigurationProperties("openmetrics.terms")
public record TermsProperties(@Nullable String version) {

    /** The longest version the database and the contract allow. */
    static final int MAX_VERSION_LENGTH = 40;

    /**
     * Creates the settings; a blank version means none.
     *
     * @param version the current version, or {@code null}
     * @throws IllegalArgumentException if the version is longer than 40 characters
     */
    public TermsProperties {
        if (version != null) {
            version = version.strip();
            if (version.isEmpty()) {
                version = null;
            } else if (version.length() > MAX_VERSION_LENGTH) {
                throw new IllegalArgumentException("openmetrics.terms.version must be at most 40 characters");
            }
        }
    }
}
