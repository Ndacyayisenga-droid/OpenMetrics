package com.openmetrics.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.net.URI;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SigV4Tests {

    /** The example credentials of AWS's Signature Version 4 documentation for S3. */
    private static final SigV4 AWS_EXAMPLE = new SigV4("us-east-1", "AKIAIOSFODNN7EXAMPLE",
            "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY");

    private static final Instant MAY_24_2013 = Instant.parse("2013-05-24T00:00:00Z");

    @Test
    void shouldPresignLikeTheAwsDocumentationExample() {
        // WHEN: "Example: Presigned URL" of the S3 API reference (Authenticating Requests: Using Query Parameters)
        final URI url = AWS_EXAMPLE.presign(URI.create("https://examplebucket.s3.amazonaws.com/test.txt"), MAY_24_2013,
                86_400);

        // THEN
        assertThat(url.toString()).isEqualTo("https://examplebucket.s3.amazonaws.com/test.txt"
                + "?X-Amz-Algorithm=AWS4-HMAC-SHA256"
                + "&X-Amz-Credential=AKIAIOSFODNN7EXAMPLE%2F20130524%2Fus-east-1%2Fs3%2Faws4_request"
                + "&X-Amz-Date=20130524T000000Z&X-Amz-Expires=86400&X-Amz-SignedHeaders=host"
                + "&X-Amz-Signature=aeeed9bbccd4d02ee5c0109b86d86835f995330da4c265957d157751f604d404");
    }

    @Test
    void shouldSignEveryQueryParameterOfAPresignedUrl() {
        // GIVEN
        final URI plain = AWS_EXAMPLE.presign(URI.create("https://examplebucket.s3.amazonaws.com/test.txt"),
                MAY_24_2013, 86_400);

        // WHEN
        final URI withDisposition = AWS_EXAMPLE.presign(URI.create("https://examplebucket.s3.amazonaws.com/test.txt"
                + "?response-content-disposition=attachment"), MAY_24_2013, 86_400);

        // THEN
        assertThat(withDisposition.getRawQuery()).contains("response-content-disposition=attachment")
                .doesNotEndWith(plain.getRawQuery().substring(plain.getRawQuery().indexOf("X-Amz-Signature")));
    }

    @Test
    void shouldSignRequestHeaders() {
        // WHEN
        final Map<String, String> headers = AWS_EXAMPLE.authorization("GET",
                URI.create("http://localhost:9000/exports?list-type=2&prefix=sites%2F"), MAY_24_2013);

        // THEN
        assertThat(headers).containsEntry("x-amz-date", "20130524T000000Z")
                .containsEntry("x-amz-content-sha256", "UNSIGNED-PAYLOAD");
        assertThat(headers.get("Authorization")).matches("AWS4-HMAC-SHA256 "
                + "Credential=AKIAIOSFODNN7EXAMPLE/20130524/us-east-1/s3/aws4_request, "
                + "SignedHeaders=host;x-amz-content-sha256;x-amz-date, Signature=[0-9a-f]{64}");
    }

    @Test
    void shouldEncodeLikeRfc3986() {
        // WHEN / THEN
        assertThat(SigV4.encode("a b/ü~*")).isEqualTo("a%20b%2F%C3%BC~%2A");
        assertThat(SigV4.encodePath("sites/x y/a.csv")).isEqualTo("sites/x%20y/a.csv");
    }

    @Test
    void shouldRefuseLinksLongerThanSevenDays() {
        // WHEN / THEN
        assertThatIllegalArgumentException().isThrownBy(() -> AWS_EXAMPLE.presign(URI.create("https://s3.test/b/k"),
                MAY_24_2013, 604_801));
    }
}
