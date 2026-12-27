package com.openmetrics.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * The bucket of {@link StorageProperties}, through the S3 API: links that expire, sizes, listing and deletion. Writing
 * is ClickHouse's ({@link #clickHouseTarget}): it streams query results into the bucket itself. Every object of a site
 * lies under {@link #sitePrefix}, so site deletion finds them all.
 */
@Service
public class ObjectStorage {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final StorageProperties properties;

    private final Clock clock;

    private final HttpClient http;

    private final @Nullable SigV4 signer;

    ObjectStorage(final StorageProperties properties, final Clock clock) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        this.signer = properties.enabled() ? new SigV4(properties.region(),
                Objects.requireNonNull(properties.accessKeyId()), Objects.requireNonNull(properties.secretAccessKey()))
                : null;
    }

    /**
     * A place ClickHouse writes to with its {@code s3} table function. {@link #toString()} leaves out the secret.
     *
     * @param url the object's URL as ClickHouse reaches it
     * @param accessKeyId the access key
     * @param secretAccessKey its secret
     */
    public record Target(String url, String accessKeyId, String secretAccessKey) {

        /** Never prints the secret. */
        @Override
        public String toString() {
            return "Target[url=" + url + ", accessKeyId=" + accessKeyId + ", secretAccessKey=***]";
        }
    }

    /**
     * Returns whether object storage is set up.
     *
     * @return {@code true} if the bucket and its credentials are configured
     */
    public boolean enabled() {
        return signer != null;
    }

    /**
     * Returns the prefix of every object of a site.
     *
     * @param siteId the site
     * @return {@code sites/<site id>/}
     */
    public static String sitePrefix(final UUID siteId) {
        return "sites/" + Objects.requireNonNull(siteId, "siteId must not be null") + "/";
    }

    /**
     * Returns where ClickHouse writes an object.
     *
     * @param key the object's key
     * @return its URL as ClickHouse reaches it, with the credentials
     * @throws IllegalStateException if object storage is not set up
     */
    public Target clickHouseTarget(final String key) {
        requireEnabled();
        final URI endpoint = properties.clickhouseEndpoint() != null ? properties.clickhouseEndpoint()
                : properties.endpoint();
        return new Target(url(Objects.requireNonNull(endpoint), key, null).toString(),
                Objects.requireNonNull(properties.accessKeyId()), Objects.requireNonNull(properties.secretAccessKey()));
    }

    /**
     * Returns a link that downloads an object without credentials until it expires.
     *
     * @param key the object's key
     * @param validity how long the link works, at most 7 days
     * @param fileName the name the browser saves the file as
     * @return the link
     * @throws IllegalStateException if object storage is not set up
     */
    public URI downloadLink(final String key, final Duration validity, final String fileName) {
        final SigV4 sigV4 = requireEnabled();
        final String disposition = "attachment; filename=\"" + fileName.replaceAll("[^A-Za-z0-9._-]", "_") + "\"";
        return sigV4.presign(url(Objects.requireNonNull(properties.endpoint()), key,
                "response-content-disposition=" + SigV4.encode(disposition)), clock.instant(), validity.toSeconds());
    }

    /**
     * Returns a link that uploads one object of an exact size with a {@code PUT} without credentials until it
     * expires. The size is signed, so an upload of another size is refused by the store.
     *
     * @param key the object's key
     * @param validity how long the link works, at most 7 days
     * @param sizeBytes the size the upload must have
     * @return the link
     * @throws IllegalStateException if object storage is not set up
     */
    public URI uploadLink(final String key, final Duration validity, final long sizeBytes) {
        final SigV4 sigV4 = requireEnabled();
        return sigV4.presign("PUT", url(Objects.requireNonNull(properties.endpoint()), key, null), clock.instant(),
                validity.toSeconds(), Map.of("content-length", Long.toString(sizeBytes)));
    }

    /**
     * Opens an object for reading; the caller closes the stream.
     *
     * @param key the object's key
     * @return its content, or empty if there is no such object
     * @throws StorageException if the store cannot be reached or refuses the request
     */
    public Optional<InputStream> open(final String key) {
        final HttpResponse<InputStream> response = send("GET", url(endpoint(), key, null),
                HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() == 404) {
            closeQuietly(response.body());
            return Optional.empty();
        }
        if (response.statusCode() != 200) {
            closeQuietly(response.body());
            expect(response.statusCode(), 200, "GET");
        }
        return Optional.of(response.body());
    }

    /**
     * Returns an object's size.
     *
     * @param key the object's key
     * @return its size in bytes, or empty if there is no such object
     * @throws StorageException if the store cannot be reached or refuses the request
     */
    public OptionalLong size(final String key) {
        final HttpResponse<Void> response = send("HEAD", url(endpoint(), key, null),
                HttpResponse.BodyHandlers.discarding());
        if (response.statusCode() == 404) {
            return OptionalLong.empty();
        }
        expect(response.statusCode(), 200, "HEAD");
        return response.headers().firstValueAsLong("Content-Length");
    }

    /**
     * Lists the keys under a prefix.
     *
     * @param prefix the prefix, such as {@link #sitePrefix}
     * @return the keys, in the store's order
     * @throws StorageException if the store cannot be reached or refuses the request
     */
    public List<String> list(final String prefix) {
        final List<String> keys = new ArrayList<>();
        @Nullable String token = null;
        do {
            final String query = "list-type=2&prefix=" + SigV4.encode(prefix)
                    + (token == null ? "" : "&continuation-token=" + SigV4.encode(token));
            final HttpResponse<InputStream> response = send("GET", url(endpoint(), "", query),
                    HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                try (InputStream body = response.body()) {
                    body.transferTo(OutputStream.nullOutputStream());
                } catch (final IOException ignored) {
                    // The status says enough.
                }
            }
            expect(response.statusCode(), 200, "list");
            final Document document = xml(response);
            final NodeList found = document.getElementsByTagName("Key");
            for (int i = 0; i < found.getLength(); i++) {
                keys.add(found.item(i).getTextContent());
            }
            final NodeList truncated = document.getElementsByTagName("IsTruncated");
            final NodeList next = document.getElementsByTagName("NextContinuationToken");
            token = truncated.getLength() > 0 && "true".equals(truncated.item(0).getTextContent())
                    && next.getLength() > 0 ? next.item(0).getTextContent() : null;
        } while (token != null);
        return List.copyOf(keys);
    }

    /**
     * Deletes an object; an object that does not exist is no error.
     *
     * @param key the object's key
     * @throws StorageException if the store cannot be reached or refuses the request
     */
    public void delete(final String key) {
        final HttpResponse<Void> response = send("DELETE", url(endpoint(), key, null),
                HttpResponse.BodyHandlers.discarding());
        if (response.statusCode() != 404) {
            expect(response.statusCode(), 204, "DELETE");
        }
    }

    /**
     * Deletes every object of a site.
     *
     * @param siteId the site
     * @return how many objects were deleted
     * @throws StorageException if the store cannot be reached or refuses a request
     */
    public int deleteSite(final UUID siteId) {
        final List<String> keys = list(sitePrefix(siteId));
        keys.forEach(this::delete);
        return keys.size();
    }

    private SigV4 requireEnabled() {
        if (signer == null) {
            throw new IllegalStateException("Object storage is not set up (openmetrics.storage)");
        }
        return signer;
    }

    private URI endpoint() {
        requireEnabled();
        return Objects.requireNonNull(properties.endpoint());
    }

    private URI url(final URI endpoint, final String key, final @Nullable String rawQuery) {
        return URI.create(endpoint + "/" + properties.bucket() + (key.isEmpty() ? "" : "/" + SigV4.encodePath(key))
                + (rawQuery == null ? "" : "?" + rawQuery));
    }

    private <T> HttpResponse<T> send(final String method, final URI url, final HttpResponse.BodyHandler<T> body) {
        final HttpRequest.Builder request = HttpRequest.newBuilder(url).timeout(TIMEOUT)
                .method(method, HttpRequest.BodyPublishers.noBody());
        for (final Map.Entry<String, String> header : requireEnabled().authorization(method, url, clock.instant())
                .entrySet()) {
            request.header(header.getKey(), header.getValue());
        }
        try {
            return http.send(request.build(), body);
        } catch (final IOException exception) {
            throw new StorageException("Object storage cannot be reached (" + method + ")", exception);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new StorageException("Interrupted while calling object storage", exception);
        }
    }

    private static void closeQuietly(final InputStream body) {
        try {
            body.close();
        } catch (final IOException exception) {
            // Nothing to read from it anyway.
        }
    }

    private static void expect(final int actual, final int status, final String what) {
        if (actual != status) {
            throw new StorageException("Object storage answered " + actual + " to " + what, null);
        }
    }

    private static Document xml(final HttpResponse<InputStream> response) {
        try (InputStream body = response.body()) {
            final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setExpandEntityReferences(false);
            final DocumentBuilder builder = factory.newDocumentBuilder();
            return builder.parse(body);
        } catch (final IOException | ParserConfigurationException | SAXException exception) {
            throw new StorageException("Object storage answered with XML that cannot be read", exception);
        }
    }
}
