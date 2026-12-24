package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import org.junit.jupiter.api.Test;

/** The committed city test database is what {@link TestCityDatabase} writes. */
class TestCityDatabaseTests {

    @Test
    void shouldHaveCommittedTheDatabaseThatTheWriterWrites() throws Exception {
        assertThat(Files.readAllBytes(TestCityDatabase.FILE))
                .as("run TestCityDatabase.main after changing its networks").isEqualTo(TestCityDatabase.bytes());
    }
}
