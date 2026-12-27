package com.openmetrics.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class EmailTemplatesTests {

    @ParameterizedTest
    @EnumSource(EmailTemplate.class)
    void shouldFillEveryPlaceholderOfEveryTemplate(final EmailTemplate template) {
        // GIVEN
        final Map<String, String> variables = new HashMap<>();
        template.variables().forEach(name -> variables.put(name, "value-of-" + name));

        // WHEN
        final EmailTemplates.Rendered rendered = EmailTemplates.render(template, variables, null);

        // THEN
        assertThat(rendered.subject()).as("subject").isNotBlank().doesNotContain("{{");
        assertThat(rendered.text()).as("text body").isNotBlank().doesNotContain("{{");
        assertThat(rendered.html()).as("HTML body").contains("<html").doesNotContain("{{");
        template.variables().forEach(name -> {
            assertThat(rendered.text()).as("text body has %s", name).contains("value-of-" + name);
            assertThat(rendered.html()).as("HTML body has %s", name).contains("value-of-" + name);
        });
    }

    @Test
    void shouldPutTheSubjectIntoTheLayout() {
        // WHEN
        final EmailTemplates.Rendered rendered = EmailTemplates.render(EmailTemplate.TEST, Map.of(), null);

        // THEN
        assertThat(rendered.subject()).isEqualTo("Open Metrics can send email");
        assertThat(rendered.html()).contains("<title>Open Metrics can send email</title>");
        assertThat(rendered.text()).contains("this is a test email from Open Metrics");
        assertThat(rendered.html()).contains("this is a test email from Open Metrics");
    }

    @Test
    void shouldAddNoUnsubscribeLinkToAnEmailTheRecipientAskedFor() {
        // WHEN
        final EmailTemplates.Rendered rendered = EmailTemplates.render(EmailTemplate.TEST, Map.of(), null);

        // THEN
        assertThat(rendered.text()).doesNotContainIgnoringCase("unsubscribe").doesNotContain("To stop these emails");
        assertThat(rendered.html()).doesNotContainIgnoringCase("unsubscribe");
    }

    @Test
    void shouldAddTheUnsubscribeLinkToBothBodies() {
        // GIVEN
        final String url = "https://app.example.com/unsubscribe?token=a&b=\"c\"";

        // WHEN
        final EmailTemplates.Rendered rendered = EmailTemplates.render(EmailTemplate.TEST, Map.of(), url);

        // THEN
        assertThat(rendered.text()).endsWith("--\nTo stop these emails: " + url + "\n");
        assertThat(rendered.html())
                .contains("<a href=\"https://app.example.com/unsubscribe?token=a&amp;b=&quot;c&quot;\">unsubscribe</a>")
                .doesNotContain(url);
    }

    @Test
    void shouldRefuseAMissingOrUnknownVariable() {
        // WHEN / THEN
        assertThatIllegalArgumentException()
                .isThrownBy(() -> EmailTemplates.render(EmailTemplate.TEST, Map.of("name", "Ada"), null))
                .withMessageContaining("unknown [name]");
    }

    @Test
    void shouldEscapeTextForHtml() {
        // WHEN
        final String escaped = EmailTemplates.escape("<script>alert('x & \"y\"')</script>");

        // THEN
        assertThat(escaped).isEqualTo("&lt;script&gt;alert(&#39;x &amp; &quot;y&quot;&#39;)&lt;/script&gt;");
    }

    @Test
    void shouldFindATemplateByItsFileName() {
        // WHEN / THEN
        assertThat(EmailTemplate.fromFileName("test")).isEqualTo(EmailTemplate.TEST);
        assertThatIllegalArgumentException().isThrownBy(() -> EmailTemplate.fromFileName("TEST"));
    }
}
