/**
 * The Notifications module: notifications by email and in the app (docs/ARCHITECTURE.md feature C8, section 8.1).
 * Other modules describe a notification ({@link com.openmetrics.notifications.Notice}) and its recipients;
 * {@link com.openmetrics.notifications.Notifications} sends it to each by the channels they chose for its kind, once.
 *
 * <p>Enabled in the roles {@link com.openmetrics.Role#APP} (the endpoints, and notifications from requests) and
 * {@link com.openmetrics.Role#WORKER} (notifications from jobs, and the cleanup), and {@link com.openmetrics.Role#ALL}.
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Notifications")
@NullMarked
package com.openmetrics.notifications;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
