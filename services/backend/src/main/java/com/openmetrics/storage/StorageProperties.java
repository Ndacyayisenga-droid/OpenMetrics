package com.openmetrics.storage;

import java.net.URI;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the Object storage module, bound from {@code openmetrics.storage}. The module is on when the endpoint,
 * the bucket and both keys are set.
 *
 * @param endpoint the S3 API's base URL as the backend and the people downloading reach it, for example
 *     {@code https://fsn1.your-objectstorage.com}; addressed path-style ({@code <endpoint>/<bucket>/<key>})
 * @param clickhouseEndpoint the same API as ClickHouse reaches it, when that differs (a container network);
 *     {@code null} for {@link #endpoint}
 * @param region the bucket's region, part of each signature
 * @param bucket the bucket
 * @param accessKeyId the access key, allowed to read, write, list and delete in the bucket only
 * @param secretAccessKey its secret
 */
@ConfigurationProperties("openmetrics.storage")
public record StorageProperties(
        @Nullable URI endpoint,
        @Nullable URI clickhouseEndpoint,
        @DefaultValue("us-east-1") String region,
        @Nullable String bucket,
        @Nullable String accessKeyId,
        @Nullable String secretAccessKey) {

    /**
     * Creates the settings; blank values count as unset.
     *
     * @param endpoint an HTTP or HTTPS URL without a path, or {@code null}
     * @param clickhouseEndpoint likewise, or {@code null}
     * @param region not blank
     * @param bucket a bucket name or {@code null}
     * @param accessKeyId a key or {@code null}
     * @param secretAccessKey a secret or {@code null}
     */
    public StorageProperties {
        endpoint = checked(endpoint, "endpoint");
        clickhouseEndpoint = checked(clickhouseEndpoint, "clickhouse-endpoint");
        if (region == null || region.isBlank()) {
            throw new IllegalArgumentException("openmetrics.storage.region must not be blank");
        }
        bucket = blankToNull(bucket);
        accessKeyId = blankToNull(accessKeyId);
        secretAccessKey = blankToNull(secretAccessKey);
        if (bucket != null && !bucket.matches("[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]")) {
            throw new IllegalArgumentException("openmetrics.storage.bucket is not a valid bucket name");
        }
    }

    /**
     * Returns whether object storage is set up.
     *
     * @return {@code true} if the endpoint, the bucket and both keys are set
     */
    public boolean enabled() {
        return endpoint != null && bucket != null && accessKeyId != null && secretAccessKey != null;
    }

    /** Never prints the secret. */
    @Override
    public String toString() {
        return "StorageProperties[endpoint=" + endpoint + ", clickhouseEndpoint=" + clickhouseEndpoint + ", region="
                + region + ", bucket=" + bucket + ", accessKeyId=" + accessKeyId + ", secretAccessKey="
                + (secretAccessKey == null ? null : "***") + "]";
    }

    private static @Nullable URI checked(final @Nullable URI uri, final String name) {
        if (uri == null || uri.toString().isBlank()) {
            return null;
        }
        final String scheme = uri.getScheme();
        if (!("http".equals(scheme) || "https".equals(scheme)) || uri.getHost() == null
                || !(uri.getRawPath() == null || uri.getRawPath().isEmpty() || "/".equals(uri.getRawPath()))
                || uri.getRawQuery() != null) {
            throw new IllegalArgumentException("openmetrics.storage." + name + " must be an http or https URL without "
                    + "a path");
        }
        return URI.create(scheme + "://" + uri.getRawAuthority());
    }

    private static @Nullable String blankToNull(final @Nullable String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
