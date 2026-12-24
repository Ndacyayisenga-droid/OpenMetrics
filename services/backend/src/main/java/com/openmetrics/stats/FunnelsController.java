package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.FunnelsApi;
import com.openmetrics.api.model.Funnel;
import com.openmetrics.api.model.FunnelInput;
import com.openmetrics.api.model.FunnelList;
import com.openmetrics.api.model.FunnelStep;
import com.openmetrics.api.model.FunnelStepType;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.stats.FunnelRepository.StepType;
import com.openmetrics.stats.FunnelRepository.StoredFunnel;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Funnels endpoints of the contract ({@link FunnelsApi}): list, create, change and delete a site's funnels. The
 * {@code Idempotency-Key} header is handled before the request gets here (identity module).
 */
@RestController
@OnlyInRoles(Role.APP)
class FunnelsController implements FunnelsApi {

    private final UserProfiles userProfiles;

    private final Funnels funnels;

    FunnelsController(final UserProfiles userProfiles, final Funnels funnels) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.funnels = Objects.requireNonNull(funnels, "funnels must not be null");
    }

    @Override
    public ResponseEntity<FunnelList> listFunnels(final UUID siteId) {
        return ResponseEntity.ok(new FunnelList(funnels.list(userProfiles.current().id(), siteId).stream()
                .map(FunnelsController::funnel).toList()));
    }

    @Override
    public ResponseEntity<Funnel> createFunnel(final UUID siteId, final FunnelInput funnelInput,
            final @Nullable String idempotencyKey) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(funnel(funnels.create(userProfiles.current().id(), siteId, input(funnelInput))));
    }

    @Override
    public ResponseEntity<Funnel> updateFunnel(final UUID siteId, final UUID funnelId, final FunnelInput funnelInput,
            final @Nullable String idempotencyKey) {
        return ResponseEntity.ok(funnel(funnels.update(userProfiles.current().id(), siteId, funnelId,
                input(funnelInput))));
    }

    @Override
    public ResponseEntity<Void> deleteFunnel(final UUID siteId, final UUID funnelId,
            final @Nullable String idempotencyKey) {
        funnels.delete(userProfiles.current().id(), siteId, funnelId);
        return ResponseEntity.noContent().build();
    }

    private static Funnels.Input input(final FunnelInput input) {
        return new Funnels.Input(input.name(), input.steps().stream().map(step -> new Funnels.StepInput(
                StepType.valueOf(step.type().getValue().toUpperCase(Locale.ROOT)), step.path(), step.eventName()))
                .toList());
    }

    private static Funnel funnel(final StoredFunnel funnel) {
        return new Funnel(funnel.id(), funnel.definition().name(), funnel.definition().steps().stream()
                .map(step -> new FunnelStep(FunnelStepType.fromValue(step.type().apiName()), step.path(),
                        step.eventName()))
                .toList(), funnel.createdAt().atOffset(ZoneOffset.UTC));
    }
}
