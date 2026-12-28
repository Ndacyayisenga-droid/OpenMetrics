package com.openmetrics.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class TermsPropertiesTests {

    @Test
    void shouldTreatABlankVersionAsNone() {
        assertThat(new TermsProperties(null).version()).isNull();
        assertThat(new TermsProperties("  ").version()).isNull();
    }

    @Test
    void shouldStripTheVersion() {
        assertThat(new TermsProperties(" 2027-01-15 ").version()).isEqualTo("2027-01-15");
    }

    @Test
    void shouldRefuseAVersionLongerThanTheDatabaseAllows() {
        assertThat(new TermsProperties("x".repeat(40)).version()).hasSize(40);
        assertThatIllegalArgumentException().isThrownBy(() -> new TermsProperties("x".repeat(41)))
                .withMessageContaining("at most 40 characters");
    }
}
