package com.openmetrics.keys;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ApiKeySecretsTests {

    @Test
    void shouldGenerateDistinctWellFormedSecrets() {
        // WHEN
        final Set<String> secrets = new HashSet<>();
        IntStream.range(0, 1_000).forEach(i -> secrets.add(ApiKeySecrets.newSecret()));

        // THEN
        assertThat(secrets).as("distinct secrets").hasSize(1_000);
        assertThat(secrets).as("secrets").allMatch(secret -> secret.matches("om_sk_[A-Za-z0-9]{40}"))
                .allMatch(ApiKeySecrets::isWellFormed);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "om_sk_", "om_pk_abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMN",
        "om_sk_abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLM", "om_sk_abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNO",
        "om_sk_abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLM-", " om_sk_abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMN",
        "om_sk_abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMN\n"})
    void shouldRefuseMalformedValues(final String value) {
        // WHEN / THEN
        assertThat(ApiKeySecrets.isWellFormed(value)).as("well-formed").isFalse();
    }

    @Test
    void shouldIdentifyAKeyByItsFirstFourteenCharacters() {
        // WHEN / THEN
        assertThat(ApiKeySecrets.prefix("om_sk_7Hq2LmZ9aB3cD4eF5gH6iJ7kL8mN9oP0qR1sT2uV")).as("prefix")
                .isEqualTo("om_sk_7Hq2LmZ9");
    }

    @Test
    void shouldHashWithSha256() {
        // WHEN / THEN: the SHA-256 test vector of "abc" (FIPS 180-2)
        assertThat(HexFormat.of().formatHex(ApiKeySecrets.hash("abc"))).as("hash")
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}
