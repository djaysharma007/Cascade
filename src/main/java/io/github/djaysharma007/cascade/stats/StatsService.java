package io.github.djaysharma007.cascade.stats;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import io.github.djaysharma007.cascade.core.ExecutionResult;
import io.github.djaysharma007.cascade.core.RunId;
import io.github.djaysharma007.cascade.core.WorkflowId;
import io.github.djaysharma007.cascade.core.WorkflowState;
import io.github.djaysharma007.cascade.engine.EngineListener;
import io.github.djaysharma007.cascade.engine.RunOutcome;
import io.github.djaysharma007.cascade.engine.RunRecord;
import io.github.djaysharma007.cascade.engine.StepRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Service for tracking, aggregating, and persisting run and productivity metrics.
 * Daily buckets are retained for 400 days with atomic persistence in ~/.cascade/stats.json.
 */
public final class StatsService implements EngineListener {

    private static final Logger log = LoggerFactory.getLogger(StatsService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final int RETENTION_DAYS = 400;
    private static final double DEFAULT_MINUTES_PER_ACTION = 1.0;

    private static final Set<String> FILE_ACTION_IDS = Set.of(
            "move-file", "copy-file", "rename-file", "delete-file"
    );

    private final Path statsFile;
    private final double minutesPerAction;
    private final Set<RunId> processedRuns = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final List<Consumer<StatsService>> listeners = new CopyOnWriteArrayList<>();

    private StatsData data;

    public StatsService() {
        this(Path.of(System.getProperty("user.home"), ".cascade", "stats.json"));
    }

    public StatsService(Path statsFile) {
        this(statsFile, DEFAULT_MINUTES_PER_ACTION);
    }

    public StatsService(Path statsFile, double minutesPerAction) {
        this.statsFile = Objects.requireNonNull(statsFile, "statsFile must not be null");
        this.minutesPerAction = minutesPerAction > 0 ? minutesPerAction : DEFAULT_MINUTES_PER_ACTION;
        this.data = load();
    }

    public synchronized void recordRun(RunRecord record) {
        if (record == null || record.outcome() == RunOutcome.RUNNING) {
            return;
        }

        // Count once when the final outcome is known
        if (!processedRuns.add(record.id())) {
            return;
        }

        String todayKey = LocalDate.now().toString();
        DayBucket currentBucket = data.dailyBuckets().getOrDefault(todayKey, DayBucket.of(todayKey));

        long fileActions = countCompletedFileActions(record);
        double minutesSaved = fileActions * minutesPerAction;

        long newTotal = currentBucket.runsTotal() + 1;
        long newSucc = currentBucket.runsSucceeded() + (record.outcome() == RunOutcome.SUCCEEDED ? 1 : 0);
        long newFail = currentBucket.runsFailed() + (record.outcome() == RunOutcome.FAILED ? 1 : 0);
        long newSkip = currentBucket.runsSkipped() + (record.outcome() == RunOutcome.SKIPPED ? 1 : 0);
        long newFiles = currentBucket.filesHandled() + fileActions;
        double newMinutes = currentBucket.estimatedMinutesSaved() + minutesSaved;

        Map<String, WorkflowDailyStats> wfStats = new HashMap<>(currentBucket.workflowStats());
        String wfId = record.workflowId().toString();
        WorkflowDailyStats existingWf = wfStats.get(wfId);

        long wfTotal = (existingWf != null ? existingWf.runsTotal() : 0) + 1;
        long wfSucc = (existingWf != null ? existingWf.runsSucceeded() : 0) + (record.outcome() == RunOutcome.SUCCEEDED ? 1 : 0);
        long wfFail = (existingWf != null ? existingWf.runsFailed() : 0) + (record.outcome() == RunOutcome.FAILED ? 1 : 0);
        long wfSkip = (existingWf != null ? existingWf.runsSkipped() : 0) + (record.outcome() == RunOutcome.SKIPPED ? 1 : 0);
        long wfFiles = (existingWf != null ? existingWf.filesHandled() : 0) + fileActions;
        double wfMinutes = (existingWf != null ? existingWf.estimatedMinutesSaved() : 0.0) + minutesSaved;

        wfStats.put(wfId, new WorkflowDailyStats(
                wfId,
                record.workflowName(),
                wfTotal,
                wfSucc,
                wfFail,
                wfSkip,
                wfFiles,
                wfMinutes,
                record.startedAt().toString(),
                record.outcome().name()
        ));

        DayBucket updatedBucket = new DayBucket(
                todayKey,
                newTotal,
                newSucc,
                newFail,
                newSkip,
                newFiles,
                newMinutes,
                wfStats
        );

        Map<String, DayBucket> updatedBuckets = new HashMap<>(data.dailyBuckets());
        updatedBuckets.put(todayKey, updatedBucket);

        // Update cumulative workflow summary
        Map<String, WorkflowSummary> cumulativeWfs = new HashMap<>(data.cumulativeWorkflows());
        WorkflowSummary existingSummary = cumulativeWfs.get(wfId);
        long cumWfTotal = (existingSummary != null ? existingSummary.runsTotal() : 0) + 1;
        long cumWfSucc = (existingSummary != null ? existingSummary.runsSucceeded() : 0) + (record.outcome() == RunOutcome.SUCCEEDED ? 1 : 0);
        long cumWfFail = (existingSummary != null ? existingSummary.runsFailed() : 0) + (record.outcome() == RunOutcome.FAILED ? 1 : 0);
        long cumWfSkip = (existingSummary != null ? existingSummary.runsSkipped() : 0) + (record.outcome() == RunOutcome.SKIPPED ? 1 : 0);
        long cumWfFiles = (existingSummary != null ? existingSummary.filesHandled() : 0) + fileActions;
        double cumWfMinutes = (existingSummary != null ? existingSummary.estimatedMinutesSaved() : 0.0) + minutesSaved;

        cumulativeWfs.put(wfId, new WorkflowSummary(
                wfId,
                record.workflowName(),
                cumWfTotal,
                cumWfSucc,
                cumWfFail,
                cumWfSkip,
                cumWfFiles,
                cumWfMinutes,
                record.startedAt().toString(),
                record.outcome().name()
        ));

        this.data = new StatsData(
                1,
                updatedBuckets,
                data.cumulativeRunsTotal() + 1,
                data.cumulativeRunsSucceeded() + (record.outcome() == RunOutcome.SUCCEEDED ? 1 : 0),
                data.cumulativeRunsFailed() + (record.outcome() == RunOutcome.FAILED ? 1 : 0),
                data.cumulativeRunsSkipped() + (record.outcome() == RunOutcome.SKIPPED ? 1 : 0),
                data.cumulativeFilesHandled() + fileActions,
                data.cumulativeEstimatedMinutesSaved() + minutesSaved,
                cumulativeWfs
        );

        pruneOldBuckets();
        save();
        notifyListeners();
    }

    public synchronized void recordUndo(RunRecord record) {
        if (record == null) {
            return;
        }

        // Reversal of run: subtract effects
        processedRuns.remove(record.id());

        String todayKey = LocalDate.now().toString();
        DayBucket currentBucket = data.dailyBuckets().get(todayKey);
        if (currentBucket == null) {
            return;
        }

        long fileActions = countCompletedFileActions(record);
        double minutesSaved = fileActions * minutesPerAction;

        long newTotal = Math.max(0, currentBucket.runsTotal() - 1);
        long newSucc = Math.max(0, currentBucket.runsSucceeded() - (record.outcome() == RunOutcome.SUCCEEDED ? 1 : 0));
        long newFail = Math.max(0, currentBucket.runsFailed() - (record.outcome() == RunOutcome.FAILED ? 1 : 0));
        long newSkip = Math.max(0, currentBucket.runsSkipped() - (record.outcome() == RunOutcome.SKIPPED ? 1 : 0));
        long newFiles = Math.max(0, currentBucket.filesHandled() - fileActions);
        double newMinutes = Math.max(0.0, currentBucket.estimatedMinutesSaved() - minutesSaved);

        Map<String, WorkflowDailyStats> wfStats = new HashMap<>(currentBucket.workflowStats());
        String wfId = record.workflowId().toString();
        WorkflowDailyStats existingWf = wfStats.get(wfId);
        if (existingWf != null) {
            long wfTotal = Math.max(0, existingWf.runsTotal() - 1);
            long wfSucc = Math.max(0, existingWf.runsSucceeded() - (record.outcome() == RunOutcome.SUCCEEDED ? 1 : 0));
            long wfFail = Math.max(0, existingWf.runsFailed() - (record.outcome() == RunOutcome.FAILED ? 1 : 0));
            long wfSkip = Math.max(0, existingWf.runsSkipped() - (record.outcome() == RunOutcome.SKIPPED ? 1 : 0));
            long wfFiles = Math.max(0, existingWf.filesHandled() - fileActions);
            double wfMinutes = Math.max(0.0, existingWf.estimatedMinutesSaved() - minutesSaved);

            wfStats.put(wfId, new WorkflowDailyStats(
                    wfId,
                    existingWf.workflowName(),
                    wfTotal,
                    wfSucc,
                    wfFail,
                    wfSkip,
                    wfFiles,
                    wfMinutes,
                    existingWf.lastRunTime(),
                    existingWf.lastOutcome()
            ));
        }

        DayBucket updatedBucket = new DayBucket(
                todayKey,
                newTotal,
                newSucc,
                newFail,
                newSkip,
                newFiles,
                newMinutes,
                wfStats
        );

        Map<String, DayBucket> updatedBuckets = new HashMap<>(data.dailyBuckets());
        updatedBuckets.put(todayKey, updatedBucket);

        this.data = new StatsData(
                1,
                updatedBuckets,
                Math.max(0, data.cumulativeRunsTotal() - 1),
                Math.max(0, data.cumulativeRunsSucceeded() - (record.outcome() == RunOutcome.SUCCEEDED ? 1 : 0)),
                Math.max(0, data.cumulativeRunsFailed() - (record.outcome() == RunOutcome.FAILED ? 1 : 0)),
                Math.max(0, data.cumulativeRunsSkipped() - (record.outcome() == RunOutcome.SKIPPED ? 1 : 0)),
                Math.max(0, data.cumulativeFilesHandled() - fileActions),
                Math.max(0.0, data.cumulativeEstimatedMinutesSaved() - minutesSaved),
                data.cumulativeWorkflows()
        );

        save();
        notifyListeners();
    }

    public synchronized AggregateStats getAggregateStats(TimeRange range) {
        LocalDate today = LocalDate.now();

        if (range == TimeRange.TODAY) {
            DayBucket todayBucket = data.dailyBuckets().get(today.toString());
            if (todayBucket == null) {
                return AggregateStats.empty();
            }
            double rate = todayBucket.runsTotal() > 0
                    ? ((double) todayBucket.runsSucceeded() / todayBucket.runsTotal()) * 100.0
                    : 0.0;
            return new AggregateStats(
                    todayBucket.runsTotal(),
                    todayBucket.runsSucceeded(),
                    todayBucket.runsFailed(),
                    todayBucket.runsSkipped(),
                    rate,
                    todayBucket.filesHandled(),
                    todayBucket.estimatedMinutesSaved()
            );
        }

        if (range == TimeRange.LAST_7_DAYS) {
            LocalDate start = today.minusDays(6);
            long total = 0, succ = 0, fail = 0, skip = 0, files = 0;
            double minutes = 0.0;

            for (LocalDate d = start; !d.isAfter(today); d = d.plusDays(1)) {
                DayBucket b = data.dailyBuckets().get(d.toString());
                if (b != null) {
                    total += b.runsTotal();
                    succ += b.runsSucceeded();
                    fail += b.runsFailed();
                    skip += b.runsSkipped();
                    files += b.filesHandled();
                    minutes += b.estimatedMinutesSaved();
                }
            }

            double rate = total > 0 ? ((double) succ / total) * 100.0 : 0.0;
            return new AggregateStats(total, succ, fail, skip, rate, files, minutes);
        }

        // ALL_TIME
        long total = data.cumulativeRunsTotal();
        long succ = data.cumulativeRunsSucceeded();
        long fail = data.cumulativeRunsFailed();
        long skip = data.cumulativeRunsSkipped();
        long files = data.cumulativeFilesHandled();
        double minutes = data.cumulativeEstimatedMinutesSaved();

        // In case cumulative was zero but daily buckets have data
        if (total == 0 && !data.dailyBuckets().isEmpty()) {
            for (DayBucket b : data.dailyBuckets().values()) {
                total += b.runsTotal();
                succ += b.runsSucceeded();
                fail += b.runsFailed();
                skip += b.runsSkipped();
                files += b.filesHandled();
                minutes += b.estimatedMinutesSaved();
            }
        }

        double rate = total > 0 ? ((double) succ / total) * 100.0 : 0.0;
        return new AggregateStats(total, succ, fail, skip, rate, files, minutes);
    }

    public synchronized List<DayActivity> getLast14DaysActivity() {
        List<DayActivity> list = new ArrayList<>();
        LocalDate today = LocalDate.now();
        for (int i = 13; i >= 0; i--) {
            LocalDate date = today.minusDays(i);
            DayBucket b = data.dailyBuckets().get(date.toString());
            if (b != null) {
                list.add(new DayActivity(date, b.runsTotal(), b.runsSucceeded(), b.runsFailed()));
            } else {
                list.add(new DayActivity(date, 0, 0, 0));
            }
        }
        return list;
    }

    public synchronized WorkflowStats getWorkflowStats(WorkflowId workflowId, String fallbackName, List<RunRecord> allRuns) {
        String idStr = workflowId.toString();
        WorkflowSummary summary = data.cumulativeWorkflows().get(idStr);

        long total = summary != null ? summary.runsTotal() : 0;
        long succ = summary != null ? summary.runsSucceeded() : 0;
        long fail = summary != null ? summary.runsFailed() : 0;
        long skip = summary != null ? summary.runsSkipped() : 0;
        long files = summary != null ? summary.filesHandled() : 0;
        double minutes = summary != null ? summary.estimatedMinutesSaved() : 0.0;

        String name = summary != null ? summary.workflowName() : fallbackName;
        Instant lastRun = summary != null && summary.lastRunTime() != null ? Instant.parse(summary.lastRunTime()) : null;
        RunOutcome lastOutcome = summary != null && summary.lastOutcome() != null ? RunOutcome.valueOf(summary.lastOutcome()) : null;

        // 14 days activity for this workflow
        List<DayActivity> daily = new ArrayList<>();
        LocalDate today = LocalDate.now();
        for (int i = 13; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            DayBucket b = data.dailyBuckets().get(d.toString());
            if (b != null && b.workflowStats().containsKey(idStr)) {
                WorkflowDailyStats wds = b.workflowStats().get(idStr);
                daily.add(new DayActivity(d, wds.runsTotal(), wds.runsSucceeded(), wds.runsFailed()));
            } else {
                daily.add(new DayActivity(d, 0, 0, 0));
            }
        }

        // Last 10 runs
        List<RunRecord> recent = allRuns != null
                ? allRuns.stream()
                .filter(r -> r.workflowId().equals(workflowId))
                .sorted(Comparator.comparing(RunRecord::startedAt).reversed())
                .limit(10)
                .toList()
                : List.of();

        if (lastRun == null && !recent.isEmpty()) {
            lastRun = recent.getFirst().startedAt();
            lastOutcome = recent.getFirst().outcome();
        }

        double rate = total > 0 ? ((double) succ / total) * 100.0 : 0.0;
        return new WorkflowStats(idStr, name, total, succ, fail, skip, rate, files, minutes, lastRun, lastOutcome, daily, recent);
    }

    public synchronized void pruneOldBuckets() {
        LocalDate cutoff = LocalDate.now().minusDays(RETENTION_DAYS);
        Map<String, DayBucket> pruned = new HashMap<>();
        for (Map.Entry<String, DayBucket> entry : data.dailyBuckets().entrySet()) {
            try {
                LocalDate date = LocalDate.parse(entry.getKey());
                if (!date.isBefore(cutoff)) {
                    pruned.put(entry.getKey(), entry.getValue());
                }
            } catch (Exception ignored) {}
        }
        if (pruned.size() != data.dailyBuckets().size()) {
            this.data = new StatsData(
                    data.schemaVersion(),
                    pruned,
                    data.cumulativeRunsTotal(),
                    data.cumulativeRunsSucceeded(),
                    data.cumulativeRunsFailed(),
                    data.cumulativeRunsSkipped(),
                    data.cumulativeFilesHandled(),
                    data.cumulativeEstimatedMinutesSaved(),
                    data.cumulativeWorkflows()
            );
        }
    }

    private long countCompletedFileActions(RunRecord record) {
        long count = 0;
        for (StepRecord step : record.steps()) {
            if (step.result() instanceof ExecutionResult.Success) {
                if (FILE_ACTION_IDS.contains(step.actionId().value())) {
                    count++;
                }
            }
        }
        return count;
    }

    private StatsData load() {
        if (!Files.exists(statsFile)) {
            return StatsData.empty();
        }
        try {
            return MAPPER.readValue(statsFile.toFile(), StatsData.class);
        } catch (Exception e) {
            log.warn("Corrupted or invalid stats file {}, starting clean: {}", statsFile, e.getMessage());
            return StatsData.empty();
        }
    }

    public synchronized void save() {
        try {
            Path parent = statsFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path temp = Files.createTempFile(parent != null ? parent : Path.of("."), "stats_", ".tmp");
            MAPPER.writeValue(temp.toFile(), data);
            try {
                Files.move(temp, statsFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, statsFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.error("Failed to save stats to {}", statsFile, e);
        }
    }

    public void addListener(Consumer<StatsService> listener) {
        listeners.add(Objects.requireNonNull(listener));
    }

    public void removeListener(Consumer<StatsService> listener) {
        listeners.remove(listener);
    }

    private void notifyListeners() {
        for (Consumer<StatsService> listener : listeners) {
            try {
                listener.accept(this);
            } catch (Exception e) {
                log.warn("Error notifying stats listener", e);
            }
        }
    }

    // EngineListener implementation
    @Override
    public void onEngineStateChanged(boolean running) {}

    @Override
    public void onWorkflowStateChanged(WorkflowId workflowId, WorkflowState state) {}

    @Override
    public void onRunUpdated(RunRecord record) {
        if (record.outcome() != RunOutcome.RUNNING) {
            recordRun(record);
        }
    }
}

