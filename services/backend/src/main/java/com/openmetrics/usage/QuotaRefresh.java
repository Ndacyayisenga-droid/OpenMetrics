package com.openmetrics.usage;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.plans.PlanChanged;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Evaluates an organization's quotas as soon as its plan changed, so a larger allowance lifts a grace period or a
 * refusal at once instead of at the next metering run (ingest still caches the answer for {@code QuotaLookup.CACHE_FOR}).
 */
@Component
@OnlyInRoles({Role.APP, Role.WORKER})
class QuotaRefresh {

    private static final Logger LOG = LoggerFactory.getLogger(QuotaRefresh.class);

    private final Quotas quotas;

    QuotaRefresh(final Quotas quotas) {
        this.quotas = Objects.requireNonNull(quotas, "quotas must not be null");
    }

    @TransactionalEventListener(fallbackExecution = true)
    void on(final PlanChanged event) {
        try {
            quotas.evaluate(event.organizationId());
        } catch (final RuntimeException exception) {
            // The next metering run evaluates it again.
            LOG.warn("Could not evaluate the quotas of organization {} after its plan changed", event.organizationId(),
                    exception);
        }
    }
}
