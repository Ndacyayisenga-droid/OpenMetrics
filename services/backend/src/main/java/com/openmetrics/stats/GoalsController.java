package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.GoalsApi;
import com.openmetrics.api.model.Goal;
import com.openmetrics.api.model.GoalCountBy;
import com.openmetrics.api.model.GoalInput;
import com.openmetrics.api.model.GoalList;
import com.openmetrics.api.model.GoalType;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.stats.GoalRepository.CountBy;
import com.openmetrics.stats.GoalRepository.StoredGoal;
import com.openmetrics.stats.GoalRepository.Type;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Goals endpoints of the contract ({@link GoalsApi}): list, create, change and delete a site's goals. The
 * {@code Idempotency-Key} header is handled before the request gets here (identity module).
 */
@RestController
@OnlyInRoles(Role.APP)
class GoalsController implements GoalsApi {

    private final UserProfiles userProfiles;

    private final Goals goals;

    GoalsController(final UserProfiles userProfiles, final Goals goals) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.goals = Objects.requireNonNull(goals, "goals must not be null");
    }

    @Override
    public ResponseEntity<GoalList> listGoals(final UUID siteId) {
        return ResponseEntity.ok(new GoalList(goals.list(userProfiles.current().id(), siteId).stream()
                .map(GoalsController::goal).toList()));
    }

    @Override
    public ResponseEntity<Goal> createGoal(final UUID siteId, final GoalInput goalInput,
            final @Nullable String idempotencyKey) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(goal(goals.create(userProfiles.current().id(), siteId, input(goalInput))));
    }

    @Override
    public ResponseEntity<Goal> updateGoal(final UUID siteId, final UUID goalId, final GoalInput goalInput,
            final @Nullable String idempotencyKey) {
        return ResponseEntity.ok(goal(goals.update(userProfiles.current().id(), siteId, goalId, input(goalInput))));
    }

    @Override
    public ResponseEntity<Void> deleteGoal(final UUID siteId, final UUID goalId,
            final @Nullable String idempotencyKey) {
        goals.delete(userProfiles.current().id(), siteId, goalId);
        return ResponseEntity.noContent().build();
    }

    private static Goals.Input input(final GoalInput input) {
        return new Goals.Input(input.name(), Type.valueOf(input.type().getValue().toUpperCase(Locale.ROOT)),
                input.path(), input.eventName(), input.countBy() == null ? CountBy.VISITS
                        : CountBy.valueOf(input.countBy().getValue().toUpperCase(Locale.ROOT)));
    }

    private static Goal goal(final StoredGoal goal) {
        return new Goal(goal.id(), goal.definition().name(), GoalType.fromValue(goal.definition().type().apiName()),
                goal.definition().path(), goal.definition().eventName(),
                GoalCountBy.fromValue(goal.definition().countBy().apiName()),
                goal.createdAt().atOffset(ZoneOffset.UTC));
    }
}
