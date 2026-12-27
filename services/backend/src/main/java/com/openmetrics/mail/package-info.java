/**
 * The Mail module: transactional email from the backend (docs/ARCHITECTURE.md, Phase 4), such as finished exports,
 * completed deletions and scheduled reports.
 *
 * <p>Other modules send with {@link com.openmetrics.mail.Mailer}: it enqueues an {@code email} job (Jobs module), and
 * a worker renders the template in plain text and HTML and sends it over SMTP, with the job runner's retries. Email is
 * off until {@code spring.mail.host} is set; the provider's credentials come only from the environment. Logs name the
 * template and the job, never the recipient or the content.
 *
 * <p>Enabled in the roles {@link com.openmetrics.Role#APP} (to send) and {@link com.openmetrics.Role#WORKER} (to
 * deliver), and {@link com.openmetrics.Role#ALL}.
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal unless they are a
 * named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Mail")
@NullMarked
package com.openmetrics.mail;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
