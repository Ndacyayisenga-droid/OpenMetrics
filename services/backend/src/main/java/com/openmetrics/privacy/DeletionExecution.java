package com.openmetrics.privacy;

import com.openmetrics.Jobs;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.audit.Actor;
import com.openmetrics.privacy.DeletionTasks.DeletionTask;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs scheduled deletions (docs/ARCHITECTURE.md section 9.2, ADR 015) in two jobs ({@link Jobs}: one instance at a
 * time each):
 *
 * <ul>
 *   <li><b>{@value #EXECUTION_JOB}</b>, once a day ({@code openmetrics.privacy.deletion-execution-cron}): starts the
 *   {@code scheduled} requests and retries the {@code failed} ones (an account deletion once its user's site
 *   deletions are done, an organization deletion once its sites' are), deletes their data in every {@linkplain SiteDataStore store} in one batch per store, and
 *   moves them to {@code verifying}. A store that fails
 *   fails its tasks and their requests.</li>
 *   <li><b>{@value #VERIFICATION_JOB}</b>, every {@code openmetrics.privacy.deletion-verification-interval}: once no
 *   store is {@linkplain SiteDataStore#busy() busy}, checks each {@code verifying} request's stores; a request with
 *   nothing left is {@code completed}, one with data left is {@code failed}.</li>
 * </ul>
 *
 * <p>A failed request is retried at the next daily run, only for its unfinished tasks. After {@value #MAX_ATTEMPTS}
 * attempts it stays {@code failed}: it is logged as an error and counted in {@value #ESCALATED_METRIC} for the
 * operator. Each change of a request's state is in the audit log; each task keeps its attempts and last error.
 */
@Component
@OnlyInRoles(Role.WORKER)
class DeletionExecution {

    static final String EXECUTION_JOB = "deletion-execution";

    static final String VERIFICATION_JOB = "deletion-verification";

    /** The most requests one run starts or verifies; the rest wait for the next run. */
    static final int BATCH = 100;

    /** Attempts per task before its request is left to the operator: three daily runs, within the 7-day promise. */
    static final int MAX_ATTEMPTS = 3;

    static final String ESCALATED_METRIC = "openmetrics.deletion.escalated";

    private static final Logger LOG = LoggerFactory.getLogger(DeletionExecution.class);

    private final DeletionRequests requests;

    private final DeletionTasks tasks;

    private final Map<String, SiteDataStore> stores;

    private final TransactionTemplate transactions;

    private final Jobs jobs;

    private final Counter escalated;

    DeletionExecution(final DeletionRequests requests, final DeletionTasks tasks, final List<SiteDataStore> stores,
            final PlatformTransactionManager transactionManager, final Jobs jobs, final MeterRegistry meters) {
        this.requests = Objects.requireNonNull(requests, "requests must not be null");
        this.tasks = Objects.requireNonNull(tasks, "tasks must not be null");
        this.stores = stores.stream().collect(Collectors.toUnmodifiableMap(SiteDataStore::name, Function.identity()));
        this.transactions = new TransactionTemplate(
                Objects.requireNonNull(transactionManager, "transactionManager must not be null"));
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.escalated = Counter.builder(ESCALATED_METRIC)
                .register(Objects.requireNonNull(meters, "meters must not be null"));
    }

    @Scheduled(cron = "${openmetrics.privacy.deletion-execution-cron:0 0 3 * * *}", zone = "UTC")
    void runExecution() {
        jobs.run(EXECUTION_JOB, Duration.ofHours(1), () -> LOG.info("Started {} deletion requests", execute()));
    }

    @Scheduled(fixedDelayString = "${openmetrics.privacy.deletion-verification-interval:15m}",
            initialDelayString = "${openmetrics.privacy.deletion-verification-interval:15m}")
    void runVerification() {
        jobs.run(VERIFICATION_JOB, Duration.ofMinutes(30), () -> LOG.info("Completed {} deletion requests", verify()));
    }

    /**
     * Starts the scheduled requests and retries the failed ones, deleting their data in every store.
     *
     * @return the number of requests started
     */
    int execute() {
        final List<DeletionRequest> failed = runnable(DeletionStatus.FAILED);
        final Map<UUID, List<DeletionTask>> failedTasks = byRequest(failed);
        final List<DeletionRequest> started = new ArrayList<>();
        for (final DeletionRequest request : runnable(DeletionStatus.SCHEDULED)) {
            if (move(request, DeletionStatus.SCHEDULED, DeletionStatus.RUNNING)) {
                started.add(request);
            }
        }
        for (final DeletionRequest request : failed) {
            if (attempts(failedTasks.get(request.id())) < MAX_ATTEMPTS
                    && move(request, DeletionStatus.FAILED, DeletionStatus.RUNNING)) {
                started.add(request);
            }
        }
        if (started.isEmpty()) {
            return 0;
        }
        final List<DeletionTask> open = byRequest(started).values().stream().flatMap(List::stream)
                .filter(task -> !task.status().equals("completed")).toList();
        for (final Map.Entry<String, List<DeletionTask>> entry
                : open.stream().collect(Collectors.groupingBy(DeletionTask::store)).entrySet()) {
            delete(entry.getKey(), entry.getValue(), started);
        }
        final Map<UUID, List<DeletionTask>> results = byRequest(started);
        for (final DeletionRequest request : started) {
            final List<DeletionTask> result = results.get(request.id());
            if (result.stream().anyMatch(task -> task.status().equals("failed"))) {
                fail(request, DeletionStatus.RUNNING, result);
            } else {
                move(request, DeletionStatus.RUNNING, DeletionStatus.VERIFYING);
            }
        }
        return started.size();
    }

    /** Deletes the data of one store for its tasks' requests: one batch, one outcome for all of them. */
    private void delete(final String storeName, final List<DeletionTask> storeTasks,
            final List<DeletionRequest> started) {
        storeTasks.forEach(task -> tasks.start(task.id()));
        final SiteDataStore store = stores.get(storeName);
        if (store == null) {
            storeTasks.forEach(task -> tasks.failed(task.id(), "No deletion exists for the store " + storeName));
            return;
        }
        final Set<UUID> ids = storeTasks.stream().map(DeletionTask::requestId).collect(Collectors.toSet());
        try {
            store.delete(started.stream().filter(request -> ids.contains(request.id())).toList());
            storeTasks.forEach(task -> tasks.deleted(task.id()));
        } catch (final RuntimeException exception) {
            LOG.error("Deleting from {} failed for {} deletion requests", storeName, ids.size(), exception);
            storeTasks.forEach(task -> tasks.failed(task.id(), describe(exception)));
        }
    }

    /**
     * Verifies the requests whose data was deleted, once no store is busy; a request whose stores have not settled
     * yet waits for the next verification.
     *
     * @return the number of requests completed
     */
    int verify() {
        final List<DeletionRequest> verifying = requests.inStatus(DeletionStatus.VERIFYING, BATCH);
        if (verifying.isEmpty() || stores.values().stream().anyMatch(SiteDataStore::busy)) {
            return 0;
        }
        final Map<UUID, List<DeletionTask>> requestTasks = byRequest(verifying);
        int completed = 0;
        for (final DeletionRequest request : verifying) {
            final List<DeletionTask> current = requestTasks.get(request.id());
            if (!settled(current, request)) {
                continue;
            }
            boolean failed = false;
            for (final DeletionTask task : current) {
                if (task.status().equals("verifying")) {
                    failed |= !verified(task, request);
                }
            }
            if (failed) {
                fail(request, DeletionStatus.VERIFYING, current);
            } else if (current.stream().allMatch(task -> Set.of("verifying", "completed").contains(task.status()))
                    && move(request, DeletionStatus.VERIFYING, DeletionStatus.COMPLETED)) {
                completed++;
            }
        }
        return completed;
    }

    /** Whether every store of the request's tasks to verify can be checked yet (a cache may not have expired). */
    private boolean settled(final List<DeletionTask> requestTasks, final DeletionRequest request) {
        return requestTasks.stream().filter(task -> task.status().equals("verifying"))
                .map(task -> stores.get(task.store()))
                .allMatch(store -> store == null || store.settled(request));
    }

    /** Checks one task's store; whether nothing is left. */
    private boolean verified(final DeletionTask task, final DeletionRequest request) {
        try {
            if (stores.get(task.store()).holdsData(request)) {
                tasks.failed(task.id(), "Data remains after the deletion");
                return false;
            }
            tasks.verified(task.id());
            return true;
        } catch (final RuntimeException exception) {
            LOG.error("Verifying deletion request {} in {} failed", request.id(), task.store(), exception);
            tasks.failed(task.id(), describe(exception));
            return false;
        }
    }

    /** Moves a request to {@code failed}; after the last attempt, leaves it to the operator. */
    private void fail(final DeletionRequest request, final DeletionStatus from, final List<DeletionTask> requestTasks) {
        move(request, from, DeletionStatus.FAILED);
        if (attempts(requestTasks) >= MAX_ATTEMPTS) {
            escalated.increment();
            LOG.error("Deletion request {} failed {} times and is not retried; the operator must resolve it "
                    + "(deletion_tasks.last_error)", request.id(), MAX_ATTEMPTS);
        }
    }

    private boolean move(final DeletionRequest request, final DeletionStatus from, final DeletionStatus to) {
        return Boolean.TRUE.equals(transactions.execute(status -> requests.move(request.id(), from, to, Actor.system())));
    }

    /**
     * Requests in a state that may run: an account deletion only once the site deletions of its user are done, and an
     * organization deletion once those of its sites are, so the organizations they delete have no sites left.
     */
    private List<DeletionRequest> runnable(final DeletionStatus status) {
        return requests.inStatus(status, BATCH).stream()
                .filter(request -> request.siteId() != null
                        || (request.isOrganization()
                                ? !requests.hasOpenSiteDeletionsOf(Objects.requireNonNull(request.organizationId()))
                                : !requests.hasOpenSiteDeletions(request.requestedBy())))
                .toList();
    }

    private Map<UUID, List<DeletionTask>> byRequest(final List<DeletionRequest> of) {
        return tasks.of(of.stream().map(DeletionRequest::id).toList()).stream()
                .collect(Collectors.groupingBy(DeletionTask::requestId));
    }

    private static int attempts(final List<DeletionTask> requestTasks) {
        return requestTasks == null ? 0 : requestTasks.stream().mapToInt(DeletionTask::attempts).max().orElse(0);
    }

    private static String describe(final RuntimeException exception) {
        return exception.getClass().getSimpleName() + ": " + exception.getMessage();
    }
}
