package com.openmetrics.explorer;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class ExplorerPropertiesTests {

    private static final Duration SECOND = Duration.ofSeconds(1);

    @Test
    void acceptsTheSmallestValidSettings() {
        assertThatCode(() -> new ExplorerProperties(Duration.ofMillis(100), Duration.ZERO, Duration.ofMillis(100),
                SECOND, 1, 1)).doesNotThrowAnyException();
    }

    @Test
    void refusesAPollIntervalUnder100Milliseconds() {
        assertThatThrownBy(() -> new ExplorerProperties(Duration.ofMillis(99), SECOND, SECOND, SECOND, 1, 1))
                .hasMessageContaining("poll-interval");
        assertThatThrownBy(() -> new ExplorerProperties(null, SECOND, SECOND, SECOND, 1, 1))
                .hasMessageContaining("poll-interval");
    }

    @Test
    void refusesANegativeOverlap() {
        assertThatThrownBy(() -> new ExplorerProperties(SECOND, Duration.ofMillis(-1), SECOND, SECOND, 1, 1))
                .hasMessageContaining("overlap");
    }

    @Test
    void refusesAHeartbeatMoreFrequentThanThePolls() {
        assertThatThrownBy(() -> new ExplorerProperties(SECOND, SECOND, Duration.ofMillis(999), SECOND, 1, 1))
                .hasMessageContaining("heartbeat-interval");
    }

    @Test
    void refusesAStreamTimeoutUnderASecond() {
        assertThatThrownBy(() -> new ExplorerProperties(SECOND, SECOND, SECOND, Duration.ofMillis(999), 1, 1))
                .hasMessageContaining("stream-timeout");
    }

    @Test
    void refusesStreamLimitsBelowOne() {
        assertThatThrownBy(() -> new ExplorerProperties(SECOND, SECOND, SECOND, SECOND, 0, 1))
                .hasMessageContaining("streams-per-user");
        assertThatThrownBy(() -> new ExplorerProperties(SECOND, SECOND, SECOND, SECOND, 1, 0))
                .hasMessageContaining("max-streams");
    }
}
