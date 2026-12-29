package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.ingest.PersonalData.Kind;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PersonalDataTests {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ada@example.com                       | EMAIL
            Contact: Ada.Lovelace+news@mail.example.co.uk today | EMAIL
            +49 30 1234567                        | PHONE
            +44 (20) 7946 0958                    | PHONE
            +14155552671                          | PHONE
            call +33-1-23-45-67-89                | PHONE
            (030) 1234-5678                       | PHONE
            030 1234 5678                         | PHONE
            212.555.0198                          | PHONE
            call 030-1234-5678 today              | PHONE
            030-1234-5678                         | PHONE
            4111 1111 1111 1111                   | PAYMENT_CARD
            4111-1111-1111-1111                   | PAYMENT_CARD
            5500005555555559                      | PAYMENT_CARD
            DE89 3704 0044 0532 0130 00           | IBAN
            GB82WEST12345698765432                | IBAN
            192.168.1.20                          | IP_ADDRESS
            from 8.8.8.8 at noon                  | IP_ADDRESS
            """)
    void shouldFindPersonalData(final String value, final Kind kind) {
        // WHEN / THEN
        assertThat(PersonalData.find(value)).as(value).contains(kind);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "pro", "", "user@", "@example.com", "ada at example dot com",
        // IDs and numbers are not phone numbers
        "1234567890", "20261225", "order-48151623", "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e",
        // UUIDs whose middle groups are all digits, and an ID built from digit groups
        "01a2b46b-0574-7967-8657-cb86b4f645ce", "12345678-1234-1234-1234-123456789012", "sku-030-1234-5678",
        "030-1234-5678-x",
        // a 16-digit ID that fails the Luhn check
        "4111111111111112",
        // an IBAN-like code with a wrong checksum
        "DE00370400440532013000",
        // versions, dates, times, prices
        "1.2.3", "v10.0.4", "2026-12-25", "12:30:15", "1,299.00", "3.14159",
        // an IPv4-like string with an octet over 255
        "300.1.1.1",
        "https://shop.example.com/checkout?step=2"
    })
    void shouldNotFlagCommonValues(final String value) {
        // WHEN / THEN
        assertThat(PersonalData.find(value)).as(value).isEmpty();
    }

    @Test
    void shouldFindPersonalDataInStringsAndStringArraysOnly() {
        // GIVEN
        final ValidatedEvent.Properties properties = new ValidatedEvent.Properties(
                Map.of("plan", "pro", "contact", "ada@example.com"),
                Map.of("phone", 4930123456.0),
                Map.of(),
                Map.of("emails", List.of("none", "grace@example.com"), "ids", List.of("4111111111111111")),
                List.of(),
                Map.of("plan", "string", "contact", "string", "phone", "integer", "emails", "string[]",
                        "ids", "integer[]"));

        // WHEN
        final Map<String, Kind> found = PersonalData.find(properties);

        // THEN: numbers are left alone, so a card number sent as a number is not found
        assertThat(found).containsExactly(Map.entry("contact", Kind.EMAIL), Map.entry("emails", Kind.EMAIL));
    }

    @Test
    void shouldCheckTheLuhnAndIbanChecksums() {
        // THEN
        assertThat(PersonalData.luhn("79927398713")).isTrue();
        assertThat(PersonalData.luhn("79927398710")).isFalse();
        assertThat(PersonalData.ibanChecksum("DE89370400440532013000")).isTrue();
        assertThat(PersonalData.ibanChecksum("DE88370400440532013000")).isFalse();
    }

    @Test
    void shouldNameTheKindWithoutTheValue() {
        // THEN
        assertThat(PersonalData.find("+49 30 1234567").map(Kind::description)).isEqualTo(Optional.of("a phone number"));
    }

    @Test
    void shouldFindPersonalDataInTheStoredPartsOfTheUrls() {
        // GIVEN / WHEN
        final List<PersonalData.UrlFinding> found = PersonalData.find(
                "https://shop.example.com/account/ada%40example.com?utm_term=%2B49%2030%201234567&utm_source=news"
                        + "&email=bob@example.com",
                "https://mail.example.org/inbox/bob@example.org?x=1");

        // THEN the path (decoded), utm_term and the referrer's path, but not the query parameter that is not stored
        assertThat(found).as("findings").containsExactly(
                new PersonalData.UrlFinding("url", "path", Kind.EMAIL),
                new PersonalData.UrlFinding("url", "utm_term", Kind.PHONE),
                new PersonalData.UrlFinding("referrer", "path", Kind.EMAIL));
    }

    @Test
    void shouldNotFlagOrdinaryUrls() {
        // GIVEN / WHEN / THEN
        assertThat(PersonalData.find("https://shop.example.com/products/2026-12-30/shoe-42?utm_source=newsletter"
                + "&utm_campaign=winter%20sale&utm_content=0193b9e2-6c1d-7a2b-a3c4-d5e6f7a8b9c0",
                "https://www.google.com/search")).as("findings").isEmpty();
        assertThat(PersonalData.find(null, null)).as("no URLs").isEmpty();
        assertThat(PersonalData.find("https://shop.example.com/bad%zzpath", null)).as("malformed escape").isEmpty();
    }
}
