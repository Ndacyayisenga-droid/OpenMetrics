package com.openmetrics.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.openmetrics.AbstractIntegrationTest;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends email through the job runner to Mailpit (the SMTP server of the local stack, deploy/docker-compose.yml) and
 * reads what arrived through Mailpit's API.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "openmetrics.jobs.poll-interval=50ms",
        "openmetrics.mail.webhook-token=" + MailIntegrationTests.WEBHOOK_TOKEN,
        "openmetrics.mail.from=Open Metrics <no-reply@openmetrics.test>",
        "openmetrics.mail.reply-to=support@openmetrics.test",
        "openmetrics.mail.test-to=operator@openmetrics.test"})
@ExtendWith(OutputCaptureExtension.class)
class MailIntegrationTests extends AbstractIntegrationTest {

    static final String WEBHOOK_TOKEN = "test-webhook-token-0123456789";

    private static final Duration WAIT = Duration.ofSeconds(20);

    private static final GenericContainer<?> MAILPIT = new GenericContainer<>("axllent/mailpit:v1.35.1")
            .withExposedPorts(1025, 8025)
            .waitingFor(Wait.forHttp("/readyz").forPort(8025));

    static {
        MAILPIT.start();
    }

    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private Mailer mailer;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper json;

    @DynamicPropertySource
    static void smtp(final DynamicPropertyRegistry registry) {
        registry.add("spring.mail.host", MAILPIT::getHost);
        registry.add("spring.mail.port", () -> MAILPIT.getMappedPort(1025));
    }

    @Test
    void shouldSendTheTestEmailAtStartup() throws Exception {
        // WHEN
        final JsonNode message = awaitMessage("operator@openmetrics.test");

        // THEN
        assertThat(message.get("Subject").asString()).isEqualTo("Open Metrics can send email");
    }

    @Test
    void shouldDeliverAPlainTextAndAnHtmlBody(final CapturedOutput output) throws Exception {
        // GIVEN
        final String to = "ada-" + UUID.randomUUID() + "@openmetrics.test";

        // WHEN
        final Optional<UUID> job = mailer.send(to, EmailTemplate.TEST, Map.of());

        // THEN
        assertThat(job).isPresent();
        final JsonNode message = awaitMessage(to);
        assertThat(message.get("From").get("Address").asString()).isEqualTo("no-reply@openmetrics.test");
        assertThat(message.get("From").get("Name").asString()).isEqualTo("Open Metrics");
        assertThat(message.get("ReplyTo").get(0).get("Address").asString()).isEqualTo("support@openmetrics.test");
        assertThat(message.get("Text").asString()).contains("this is a test email from Open Metrics")
                .doesNotContain("<p>");
        assertThat(message.get("HTML").asString()).contains("<p>").contains("this is a test email from Open Metrics");
        final JsonNode headers = headers(message);
        assertThat(headers.get("Content-Type").get(0).asString()).startsWith("multipart/");
        assertThat(headers.get("Auto-Submitted").get(0).asString()).isEqualTo("auto-generated");
        assertThat(headers.has("List-Unsubscribe")).as("List-Unsubscribe").isFalse();
        awaitStatus(job.get(), "succeeded");
        // Logs name the template and the job, never the recipient.
        assertThat(output.getAll()).contains("Sent the test email of job " + job.get()).doesNotContain(to);
    }

    @Test
    void shouldDeliverAnEmailInTheRecipientsLanguage() throws Exception {
        // GIVEN
        final String to = "clara-" + UUID.randomUUID() + "@openmetrics.test";
        final String unsubscribe = "https://app.openmetrics.test/unsubscribe/" + UUID.randomUUID();

        // WHEN
        final Optional<UUID> job = mailer.send(to, EmailTemplate.TEST, Language.DE, Map.of(), unsubscribe);

        // THEN
        assertThat(job).isPresent();
        final JsonNode message = awaitMessage(to);
        assertThat(message.get("Subject").asString()).isEqualTo("Open Metrics kann E-Mails senden");
        assertThat(message.get("Text").asString()).contains("dies ist eine Test-E-Mail von Open Metrics")
                .contains("Um diese E-Mails abzubestellen: " + unsubscribe);
        assertThat(message.get("HTML").asString()).contains("<html lang=\"de\">");
        awaitStatus(job.get(), "succeeded");
    }

    @Test
    void shouldOfferOneClickUnsubscribe() throws Exception {
        // GIVEN
        final String to = "bob-" + UUID.randomUUID() + "@openmetrics.test";
        final String unsubscribe = "https://app.openmetrics.test/unsubscribe/" + UUID.randomUUID();

        // WHEN
        mailer.send(to, EmailTemplate.TEST, Map.of(), unsubscribe);

        // THEN
        final JsonNode message = awaitMessage(to);
        final JsonNode headers = headers(message);
        assertThat(headers.get("List-Unsubscribe").get(0).asString()).isEqualTo("<" + unsubscribe + ">");
        assertThat(headers.get("List-Unsubscribe-Post").get(0).asString()).isEqualTo("List-Unsubscribe=One-Click");
        assertThat(message.get("Text").asString()).contains("To stop these emails: " + unsubscribe);
        assertThat(message.get("HTML").asString()).contains("href=\"" + unsubscribe + "\"");
    }

    @Test
    void shouldRefuseABadAddressOrVariablesBeforeQueueing() {
        // GIVEN
        final Integer before = jdbc.queryForObject("SELECT count(*) FROM jobs WHERE type = 'email'", Integer.class);

        // WHEN / THEN
        assertThatIllegalArgumentException()
                .isThrownBy(() -> mailer.send("not an address", EmailTemplate.TEST, Map.of()));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> mailer.send("ok@openmetrics.test", EmailTemplate.TEST, Map.of("x", "y")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM jobs WHERE type = 'email'", Integer.class))
                .isEqualTo(before);
    }

    @Test
    void shouldRejectAnEmailEventWithoutTheWebhookToken() throws Exception {
        // GIVEN
        final String to = "nobody-" + UUID.randomUUID() + "@openmetrics.test";

        // WHEN
        final HttpResponse<String> missing = postEvent(null, "hard_bounce", to);
        final HttpResponse<String> wrong = postEvent("not-the-webhook-token-at-all", "hard_bounce", to);

        // THEN
        assertThat(missing.statusCode()).isEqualTo(401);
        assertThat(wrong.statusCode()).isEqualTo(401);
        assertThat(json.readTree(wrong.body()).get("code").asString()).isEqualTo("unauthenticated");
        assertThat(isSuppressed(to)).isFalse();
    }

    @Test
    void shouldDropEmailsToAnAddressThatHardBounced(final CapturedOutput output) throws Exception {
        // GIVEN
        final String to = "bounce-" + UUID.randomUUID() + "@openmetrics.test";
        final HttpResponse<String> response = postEvent(WEBHOOK_TOKEN, "hard_bounce", to.toUpperCase(Locale.ROOT));
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(json.readTree(response.body()).get("received").asBoolean()).isTrue();

        // WHEN
        final Optional<UUID> job = mailer.send(to, EmailTemplate.TEST, Map.of());

        // THEN
        assertThat(job).isPresent();
        awaitStatus(job.get(), "succeeded");
        assertThat(output.getAll()).contains("Dropped the test email of job " + job.get())
                .contains("Suppressed an address after a hard_bounce event").doesNotContain(to);
        final String query = URLEncoder.encode("to:\"" + to + "\"", StandardCharsets.UTF_8);
        assertThat(get("/api/v1/search?query=" + query).get("messages_count").asInt()).isZero();
    }

    @Test
    void shouldKeepSendingToAnAddressThatSoftBounced() throws Exception {
        // GIVEN
        final String to = "soft-" + UUID.randomUUID() + "@openmetrics.test";
        assertThat(postEvent(WEBHOOK_TOKEN, "soft_bounce", to).statusCode()).isEqualTo(200);
        assertThat(postEvent(WEBHOOK_TOKEN, "delivered", to).statusCode()).isEqualTo(200);

        // WHEN
        final Optional<UUID> job = mailer.send(to, EmailTemplate.TEST, Map.of());

        // THEN
        assertThat(isSuppressed(to)).isFalse();
        assertThat(job).isPresent();
        awaitMessage(to);
    }

    @Test
    void shouldStoreOnlyAHashOfASuppressedAddress() throws Exception {
        // GIVEN
        final String to = "spam-" + UUID.randomUUID() + "@openmetrics.test";

        // WHEN
        assertThat(postEvent(WEBHOOK_TOKEN, "spam", to).statusCode()).isEqualTo(200);
        assertThat(postEvent(WEBHOOK_TOKEN, "spam", to).statusCode()).isEqualTo(200);

        // THEN
        assertThat(jdbc.queryForObject("SELECT reason FROM email_suppressions WHERE address_hash = ?", String.class,
                EmailSuppressions.hash(to))).isEqualTo("spam");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_suppressions WHERE address_hash = ?",
                Integer.class, EmailSuppressions.hash(to))).isEqualTo(1);
    }

    private boolean isSuppressed(final String address) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM email_suppressions WHERE address_hash = ?)", Boolean.class,
                EmailSuppressions.hash(address)));
    }

    private HttpResponse<String> postEvent(final @Nullable String token, final String event, final String email)
            throws IOException, InterruptedException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/v1/public/email/events"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(
                        Map.of("event", event, "email", email, "message-id", "<1@openmetrics.test>"))));
        if (token != null) {
            request.header("X-Webhook-Token", token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode awaitMessage(final String to) throws IOException, InterruptedException {
        final Instant deadline = Instant.now().plus(WAIT);
        final String query = URLEncoder.encode("to:\"" + to + "\"", StandardCharsets.UTF_8);
        while (Instant.now().isBefore(deadline)) {
            final JsonNode found = get("/api/v1/search?query=" + query);
            if (found.get("messages_count").asInt() > 0) {
                return get("/api/v1/message/" + found.get("messages").get(0).get("ID").asString());
            }
            Thread.sleep(100);
        }
        throw new AssertionError("No email to " + to + " arrived within " + WAIT);
    }

    private void awaitStatus(final UUID job, final String status) throws InterruptedException {
        final Instant deadline = Instant.now().plus(WAIT);
        String current = null;
        while (Instant.now().isBefore(deadline)) {
            current = jdbc.queryForObject("SELECT status FROM jobs WHERE id = ?", String.class, job);
            if (status.equals(current)) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Job " + job + " is " + current + ", not " + status);
    }

    private JsonNode headers(final JsonNode message) throws IOException, InterruptedException {
        return get("/api/v1/message/" + message.get("ID").asString() + "/headers");
    }

    private JsonNode get(final String path) throws IOException, InterruptedException {
        final URI uri = URI.create("http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(8025) + path);
        final HttpResponse<String> response = http.send(HttpRequest.newBuilder(uri).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("GET %s", path).isEqualTo(200);
        return json.readTree(response.body());
    }
}
