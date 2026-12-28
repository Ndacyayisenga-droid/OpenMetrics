package com.openmetrics.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MailerTests {

    @Test
    void shouldAcceptAPlainAddress() {
        // WHEN / THEN
        assertThat(Mailer.address(" ada@example.com ")).isEqualTo("ada@example.com");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "ada", "ada@", "@example.com", "ada@example.com, bob@example.com",
        "Ada <ada@example.com>", "team: ada@example.com;", "ada@example.com\r\nBcc: bob@example.com"})
    void shouldRefuseAnythingButOneAddress(final String to) {
        // WHEN / THEN
        assertThatIllegalArgumentException().isThrownBy(() -> Mailer.address(to));
    }

    @Test
    void shouldCheckTheSettings() {
        // WHEN / THEN
        assertThatIllegalArgumentException().isThrownBy(() -> new MailProperties(" ", null, 8, null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new MailProperties("a@example.com", null, 0, null, null));
        assertThat(new MailProperties("a@example.com", " ", 8, "", null).replyTo()).isNull();
        assertThat(new MailProperties("a@example.com", null, 8, " ops@example.com ", null).testTo())
                .isEqualTo("ops@example.com");
    }
}
