package com.openmetrics.billing;

import com.openmetrics.Jobs;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.mail.EmailTemplate;
import com.openmetrics.notifications.Notice;
import com.openmetrics.notifications.NotificationKind;
import com.openmetrics.notifications.Notifications;
import com.openmetrics.plans.Allowance;
import com.openmetrics.plans.Feature;
import com.openmetrics.plans.Plan;
import com.openmetrics.plans.Subscriptions;
import com.openmetrics.usage.MonthlyUsage;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Announces the end of early access (ADR 022): once {@code openmetrics.billing.early-access-ends-on} is set, the owners
 * of every organization still on early access are told by email and in the app when it ends, how many events the
 * organization recorded last month and which plan fits them, and, with
 * {@code openmetrics.billing.early-access-coupon}, that checkout gives early-access organizations a discount. Runs every
 * {@code openmetrics.billing.notice-interval} on one instance; each owner is told once per end date, so an
 * organization that joins early access later, or a run that failed halfway, is told at the next run. Moving the
 * organizations to Free on that day stays {@code db/runbooks/end-early-access.sql}.
 */
@Component
@OnlyInRoles(Role.WORKER)
class EarlyAccessEnding {

    private static final String TASK = "early-access-ending";

    private static final Logger LOG = LoggerFactory.getLogger(EarlyAccessEnding.class);

    private final BillingProperties properties;

    private final BillingRepository repository;

    private final Subscriptions subscriptions;

    private final MonthlyUsage usage;

    private final Notifications notifications;

    private final Jobs jobs;

    private final Clock clock;

    EarlyAccessEnding(final BillingProperties properties, final BillingRepository repository,
            final Subscriptions subscriptions, final MonthlyUsage usage, final Notifications notifications,
            final Jobs jobs, final Clock clock) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.subscriptions = Objects.requireNonNull(subscriptions, "subscriptions must not be null");
        this.usage = Objects.requireNonNull(usage, "usage must not be null");
        this.notifications = Objects.requireNonNull(notifications, "notifications must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(fixedDelayString = "${openmetrics.billing.notice-interval:1h}",
            initialDelayString = "${openmetrics.billing.notice-interval:1h}")
    void run() {
        jobs.run(TASK, Duration.ofMinutes(30), () -> LOG.info("Told {} early-access organizations", announce()));
    }

    /**
     * Tells the owners of every organization on early access that it ends, unless no end is set or it has passed.
     *
     * @return how many organizations were looked at
     */
    int announce() {
        final @Nullable LocalDate endsOn = properties.earlyAccessEndsOn();
        final LocalDate today = clock.instant().atZone(ZoneOffset.UTC).toLocalDate();
        if (endsOn == null || endsOn.isBefore(today)) {
            return 0;
        }
        final List<Plan> plans = subscriptions.plans();
        final YearMonth lastMonth = YearMonth.from(today).minusMonths(1);
        final List<UUID> organizations = subscriptions.onEarlyAccess();
        for (final UUID organizationId : organizations) {
            notifyOwners(organizationId, endsOn, plans, lastMonth);
        }
        return organizations.size();
    }

    /**
     * Tells the owners of one organization that early access ends; an owner told about this day before is not told
     * again.
     *
     * @param organizationId the organization
     * @param endsOn the day early access ends
     * @param plans every plan, to name the one that fits
     * @param month the month whose events the notice gives
     */
    void notifyOwners(final UUID organizationId, final LocalDate endsOn, final List<Plan> plans,
            final YearMonth month) {
        final long events = usage.productionEvents(organizationId, month);
        notifyOwners(organizationId, endsOn, events, fitting(plans, events).map(Plan::name).orElse(null));
    }

    /**
     * The plan that fits a month's events: of the plans with an event allowance, the smallest that covers them, or the
     * largest if none does.
     *
     * @param plans every plan
     * @param events the events of a month
     * @return the plan, or empty if no plan has an event allowance
     */
    static Optional<Plan> fitting(final List<Plan> plans, final long events) {
        final List<Plan> limited = plans.stream()
                .filter(plan -> {
                    final Allowance allowance = plan.allowance(Feature.EVENTS);
                    return allowance.included() && allowance.quantity() != null;
                })
                .sorted(Comparator.comparingLong(plan -> Objects.requireNonNull(
                        plan.allowance(Feature.EVENTS).quantity())))
                .toList();
        return limited.stream()
                .filter(plan -> Objects.requireNonNull(plan.allowance(Feature.EVENTS).quantity()) >= events)
                .findFirst()
                .or(() -> limited.isEmpty() ? Optional.empty() : Optional.of(limited.getLast()));
    }

    private void notifyOwners(final UUID organizationId, final LocalDate endsOn, final long events,
            final @Nullable String planName) {
        final String name = repository.organizationName(organizationId);
        final boolean discount = properties.earlyAccessCoupon() != null;
        final NotificationKind kind = NotificationKind.BILLING_EARLY_ACCESS_ENDING;
        notifications.sendToOwners(Notice.localized(kind, organizationId, "/billing",
                kind.key() + ":" + organizationId + ":" + endsOn, language -> {
                    final String day = language.day(endsOn);
                    final String count = language.integer(events);
                    final String fit = planName == null ? ""
                            : language.text(" The plan that fits it is " + planName + ".",
                                    " Dazu passt der Tarif " + planName + ".");
                    final String offer = discount
                            ? language.text(" Subscribe before then and the first months are discounted, as thanks "
                                    + "for testing Open Metrics early.",
                                    " Wenn Sie vorher ein Abonnement abschließen, sind die ersten Monate als Dank "
                                    + "für Ihr frühes Testen günstiger.")
                            : "";
                    final Map<String, String> variables = new HashMap<>();
                    variables.put("organization_name", name);
                    variables.put("ends_on", day);
                    variables.put("events", count);
                    variables.put("plan_advice", fit.strip());
                    variables.put("offer", offer.strip());
                    variables.put("billing_url", properties.link("/billing"));
                    return new Notice.Content(
                            language.text("Early access for " + name + " ends on " + day,
                                    "Der frühe Zugang von " + name + " endet am " + day),
                            language.text("After that day the organization is on the free plan unless you choose a "
                                    + "plan on Billing & Usage; its data is kept. Last month it recorded " + count
                                    + " events." + fit + offer,
                                    "Danach ist die Organisation im kostenlosen Tarif, wenn Sie unter Abrechnung & "
                                    + "Nutzung keinen Tarif wählen; ihre Daten bleiben erhalten. Im letzten Monat hat "
                                    + "sie " + count + " Ereignisse erfasst." + fit + offer),
                            variables);
                }).withEmail(EmailTemplate.BILLING_EARLY_ACCESS_ENDING));
    }
}
