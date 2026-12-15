package com.openelements.openmetrics.sites;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Generated tracking keys match the stored format and do not repeat. */
class TrackingKeysTests {

    @Test
    void shouldGenerateKeysInTheStoredFormat() {
        // WHEN
        final String key = TrackingKeys.newKey();

        // THEN: the format of the tracking_keys.key CHECK constraint, with 32 random characters
        assertThat(key).as("key").matches("om_pk_[A-Za-z0-9]{32}");
    }

    @Test
    void shouldNotRepeatKeys() {
        // WHEN
        final Set<String> keys = new HashSet<>();
        IntStream.range(0, 10_000).forEach(i -> keys.add(TrackingKeys.newKey()));

        // THEN
        assertThat(keys).as("distinct keys").hasSize(10_000);
    }
}
