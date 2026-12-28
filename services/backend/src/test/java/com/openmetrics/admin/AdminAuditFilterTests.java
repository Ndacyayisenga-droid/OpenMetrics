package com.openmetrics.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/** {@link AdminAuditFilter}: a call runs only once its row is written, and the row gets the call's outcome. */
class AdminAuditFilterTests {

    private static final AdminProperties.Identity IDENTITY = new AdminProperties.Identity(
            URI.create("https://staff.test"), "staff", null, "roles", List.of("otp"));

    @Test
    void shouldRefuseACallItCannotRecord() throws Exception {
        // GIVEN: the audit table cannot be written
        final RecordingAudit audit = new RecordingAudit(true);
        final MockFilterChain chain = new MockFilterChain();
        final MockHttpServletResponse response = new MockHttpServletResponse();

        // WHEN
        new AdminAuditFilter(audit, IDENTITY, JsonMapper.builder().build())
                .doFilter(new MockHttpServletRequest("POST", "/internal/admin/v1/plans"), response, chain);

        // THEN
        assertThat(chain.getRequest()).as("the call did not run").isNull();
        assertThat(response.getStatus()).as("status").isEqualTo(503);
        assertThat(response.getContentAsString()).as("code").contains("\"code\":\"service_unavailable\"");
    }

    @Test
    void shouldCompleteTheRowWithTheStatusAndTheDescription() throws Exception {
        // GIVEN
        final RecordingAudit audit = new RecordingAudit(false);
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal/admin/v1/me");
        final MockHttpServletResponse response = new MockHttpServletResponse();
        final AdminAudit.Description description = new AdminAudit.Description("staff.viewed", "staff", "s-1", null);

        // WHEN
        new AdminAuditFilter(audit, IDENTITY, JsonMapper.builder().build()).doFilter(request, response,
                (req, res) -> {
                    req.setAttribute(AdminAudit.ATTRIBUTE, description);
                    ((MockHttpServletResponse) res).setStatus(204);
                });

        // THEN
        assertThat(audit.opened).as("opened").containsExactly("GET /internal/admin/v1/me");
        assertThat(audit.completed).as("completed").containsExactly("204 staff.viewed");
    }

    @Test
    void shouldRecordACallThatFailedAsAnError() {
        // GIVEN
        final RecordingAudit audit = new RecordingAudit(false);

        // WHEN
        try {
            new AdminAuditFilter(audit, IDENTITY, JsonMapper.builder().build()).doFilter(
                    new MockHttpServletRequest("GET", "/internal/admin/v1/me"), new MockHttpServletResponse(),
                    (req, res) -> {
                        throw new IllegalStateException("boom");
                    });
        } catch (final Exception expected) {
            // the error goes on to the error handling
        }

        // THEN
        assertThat(audit.completed).as("completed").containsExactly("500 null");
    }

    /** Records what the filter writes instead of writing it; fails to open a row if asked to. */
    private static final class RecordingAudit extends AdminAudit {

        private final boolean failing;

        private final List<String> opened = new ArrayList<>();

        private final List<String> completed = new ArrayList<>();

        RecordingAudit(final boolean failing) {
            super(new JdbcTemplate());
            this.failing = failing;
        }

        @Override
        UUID open(final @Nullable Staff staff, final String method, final String path,
                final @Nullable String requestId) {
            if (failing) {
                throw new DataAccessResourceFailureException("down");
            }
            opened.add(method + " " + path);
            return UUID.randomUUID();
        }

        @Override
        void complete(final UUID id, final int status, final @Nullable Description description) {
            completed.add(status + " " + (description == null ? null : description.action()));
        }
    }
}
