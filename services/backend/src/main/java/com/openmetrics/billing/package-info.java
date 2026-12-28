/**
 * The Billing module: subscriptions, invoices and VAT through Stripe (docs/ARCHITECTURE.md section 11.3, feature C6).
 * Owners subscribe through Stripe Checkout and manage the subscription in Stripe's customer portal; Stripe's webhook
 * events, each handled once, move the organization between plans through the Plans module. Payment data stays at
 * Stripe.
 *
 * <p>Enabled in the roles {@link com.openmetrics.Role#APP} (the endpoints and the webhook) and
 * {@link com.openmetrics.Role#WORKER} (the cleanup of handled event ids), and {@link com.openmetrics.Role#ALL}.
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Billing")
@NullMarked
package com.openmetrics.billing;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
