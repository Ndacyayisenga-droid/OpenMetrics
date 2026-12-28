package com.openmetrics.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.openmetrics.jobs.JobQueue;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

@ExtendWith(OutputCaptureExtension.class)
class MailerWithoutSmtpTests {

    @Test
    void shouldSendNothingAndSaySoWithoutAnSmtpServer(final CapturedOutput output) {
        // GIVEN
        final JobQueue jobs = mock(JobQueue.class);
        final Mailer mailer = new Mailer(jobs, new MailProperties("no-reply@example.com", null, 8, null, null),
                new StaticListableBeanFactory().getBeanProvider(JavaMailSender.class), "");

        // WHEN
        final boolean sent = mailer.send("ada@example.com", EmailTemplate.TEST, Map.of()).isPresent();

        // THEN
        assertThat(mailer.enabled()).isFalse();
        assertThat(sent).isFalse();
        verifyNoInteractions(jobs);
        assertThat(output.getAll()).contains("Email is not configured (spring.mail.host): the test email is not sent")
                .doesNotContain("ada@example.com");
    }

    @Test
    void shouldTakeABlankHostForNone() {
        // GIVEN: Spring Boot makes a sender for any host property, even an empty one
        final StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("mailSender", new JavaMailSenderImpl());
        final ObjectProvider<JavaMailSender> sender = beans.getBeanProvider(JavaMailSender.class);
        final JobQueue jobs = mock(JobQueue.class);
        final MailProperties properties = new MailProperties("no-reply@example.com", null, 8, null, null);

        // WHEN / THEN
        assertThat(new Mailer(jobs, properties, sender, " ").enabled()).isFalse();
        assertThat(new Mailer(jobs, properties, sender, "smtp.example.com").enabled()).isTrue();
    }
}
