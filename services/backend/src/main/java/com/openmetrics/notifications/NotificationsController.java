package com.openmetrics.notifications;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.api.NotificationsApi;
import com.openmetrics.api.model.Notification;
import com.openmetrics.api.model.NotificationList;
import com.openmetrics.api.model.NotificationSetting;
import com.openmetrics.api.model.NotificationSettings;
import com.openmetrics.api.model.NotificationSettingsUpdate;
import com.openmetrics.api.model.NotificationSettingsUpdateSettingsInner;
import com.openmetrics.api.model.NotificationsRead;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.notifications.NotificationRepository.Channels;
import com.openmetrics.notifications.NotificationRepository.Stored;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Notifications endpoints of the contract ({@link NotificationsApi}): the signed-in user's notification centre and
 * channels per kind. The {@code Idempotency-Key} header is handled before the request gets here (identity module).
 */
@RestController
@OnlyInRoles(Role.APP)
class NotificationsController implements NotificationsApi {

    /** The notification centre shows at most this many (contracts/openapi.yaml, {@code NotificationList.data}). */
    static final int LIMIT = 50;

    private final UserProfiles userProfiles;

    private final NotificationRepository repository;

    private final Clock clock;

    NotificationsController(final UserProfiles userProfiles, final NotificationRepository repository,
            final Clock clock) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public ResponseEntity<NotificationList> listNotifications() {
        final UUID userId = userProfiles.current().id();
        return ResponseEntity.ok(new NotificationList(repository.list(userId, LIMIT).stream()
                .map(NotificationsController::notification).toList(), repository.unread(userId)));
    }

    @Override
    public ResponseEntity<Void> markNotificationsRead(final NotificationsRead notificationsRead,
            final @Nullable String idempotencyKey) {
        // The generated record makes a missing list an empty one.
        final @Nullable List<UUID> listed = notificationsRead.ids();
        final List<UUID> ids = listed == null ? List.of() : listed;
        final boolean all = Boolean.TRUE.equals(notificationsRead.all());
        if (all == !ids.isEmpty() || Boolean.FALSE.equals(notificationsRead.all())) {
            throw new ValidationFailedException(new FieldError("", "out_of_range",
                    "Send either the IDs of the notifications or \"all\": true."));
        }
        repository.markRead(userProfiles.current().id(), all ? null : ids, clock.instant());
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<NotificationSettings> getNotificationSettings() {
        return ResponseEntity.ok(settings(userProfiles.current().id()));
    }

    @Override
    @Transactional
    public ResponseEntity<NotificationSettings> updateNotificationSettings(
            final NotificationSettingsUpdate notificationSettingsUpdate, final @Nullable String idempotencyKey) {
        final UUID userId = userProfiles.current().id();
        final List<NotificationSettingsUpdateSettingsInner> settings = notificationSettingsUpdate.settings();
        final List<FieldError> errors = new ArrayList<>();
        final Set<NotificationKind> seen = new HashSet<>();
        for (int i = 0; i < settings.size(); i++) {
            final NotificationSettingsUpdateSettingsInner setting = settings.get(i);
            final NotificationKind kind = kind(setting.kind());
            final String pointer = "/settings/" + i;
            if (!seen.add(kind)) {
                errors.add(new FieldError(pointer + "/kind", "out_of_range", "Each kind may be listed once."));
            } else if (kind.required() && (!setting.inApp() || kind.emailable() && !setting.email())) {
                errors.add(new FieldError(pointer, "out_of_range",
                        "This notification is required and cannot be turned off."));
            } else if (!kind.emailable() && setting.email()) {
                errors.add(new FieldError(pointer + "/email", "out_of_range",
                        "This notification is not sent by email: its email comes on its own."));
            }
        }
        if (!errors.isEmpty()) {
            throw new ValidationFailedException(errors.toArray(FieldError[]::new));
        }
        for (final NotificationSettingsUpdateSettingsInner setting : settings) {
            repository.saveSetting(userId, setting.kind().getValue(), new Channels(setting.email(),
                    setting.inApp()));
        }
        return ResponseEntity.ok(settings(userId));
    }

    private NotificationSettings settings(final UUID userId) {
        final Map<String, Channels> stored = repository.settings(userId);
        return new NotificationSettings(Arrays.stream(NotificationKind.values()).map(kind -> {
            final Channels channels = Notifications.channels(kind,
                    stored.getOrDefault(kind.key(), Channels.DEFAULT));
            return new NotificationSetting(com.openmetrics.api.model.NotificationKind.fromValue(kind.key()),
                    channels.email(), channels.inApp(), kind.required());
        }).toList());
    }

    private static NotificationKind kind(final com.openmetrics.api.model.NotificationKind kind) {
        return NotificationKind.of(kind.getValue()).orElseThrow(() -> new IllegalStateException(
                "The contract has a kind the backend does not know: " + kind.getValue()));
    }

    private static Notification notification(final Stored stored) {
        return new Notification(stored.id(), com.openmetrics.api.model.NotificationKind.fromValue(stored.kind()),
                stored.organizationId(), stored.title(), stored.body(), stored.link(), stored.createdAt(),
                stored.readAt());
    }
}
