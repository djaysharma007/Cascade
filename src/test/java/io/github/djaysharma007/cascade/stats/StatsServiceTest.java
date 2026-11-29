package io.github.djaysharma007.cascade.stats;

import io.github.djaysharma007.cascade.core.ExecutionResult;
import io.github.djaysharma007.cascade.core.PluginId;
import io.github.djaysharma007.cascade.core.RunId;
import io.github.djaysharma007.cascade.core.WorkflowId;
import io.github.djaysharma007.cascade.engine.RunOutcome;
import io.github.djaysharma007.cascade.engine.RunRecord;
import io.github.djaysharma007.cascade.engine.StepRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class StatsServiceTest {

    @TempDir
    Path tempFolder;

    @Test
    void aggregatesAcrossTimeRanges() {
        Path statsFile = tempFolder.resolve("stats_ranges.json");
        StatsService stats = new StatsService(statsFile, 1.0);

        WorkflowId wf1 = WorkflowId.random();

        // 1. Run Today: Succeeded with 2 file actions
        RunRecord runToday = new RunRecord(
                RunId.random(),
                wf1,
                "Range Test",
                Instant.now(),
                Instant.now().plusMillis(200),
                RunOutcome.SUCCEEDED,
                "Manual",
                List.of(
                        new StepRecord(0, PluginId.of("move-file"), "Move file", new ExecutionResult.Success(Map.of("movedTo", "/dest1")), 50L),
                        new StepRecord(1, PluginId.of("copy-file"), "Copy file", new ExecutionResult.Success(Map.of("copiedTo", "/dest2")), 50L)
                )
        );
        stats.recordRun(runToday);

        // 2. Query Today
        AggregateStats todayStats = stats.getAggregateStats(TimeRange.TODAY);
        assertThat(todayStats.totalRuns()).isEqualTo(1);
        assertThat(todayStats.succeededRuns()).isEqualTo(1);
        assertThat(todayStats.filesHandled()).isEqualTo(2);
        assertThat(todayStats.estimatedMinutesSaved()).isEqualTo(2.0);
        assertThat(todayStats.successRate()).isEqualTo(100.0);

        // 3. Query Last 7 Days
        AggregateStats weekStats = stats.getAggregateStats(TimeRange.LAST_7_DAYS);
        assertThat(weekStats.totalRuns()).isEqualTo(1);
        assertThat(weekStats.filesHandled()).isEqualTo(2);

        // 4. Query All Time
        AggregateStats allStats = stats.getAggregateStats(TimeRange.ALL_TIME);
        assertThat(allStats.totalRuns()).isEqualTo(1);
        assertThat(allStats.filesHandled()).isEqualTo(2);
    }

    @Test
    void dailyBucketRollOffPurgesEntriesOlderThan400Days() throws Exception {
        Path statsFile = tempFolder.resolve("stats_rolloff.json");

        // Manually write JSON containing an entry from 405 days ago and an entry from today
        LocalDate oldDate = LocalDate.now().minusDays(405);
        LocalDate recentDate = LocalDate.now().minusDays(10);

        DayBucket oldBucket = new DayBucket(oldDate.toString(), 5, 5, 0, 0, 5, 5.0, Map.of());
        DayBucket recentBucket = new DayBucket(recentDate.toString(), 2, 2, 0, 0, 2, 2.0, Map.of());

        Map<String, DayBucket> buckets = new HashMap<>();
        buckets.put(oldDate.toString(), oldBucket);
        buckets.put(recentDate.toString(), recentBucket);

        StatsData initialData = new StatsData(1, buckets, 7, 7, 0, 0, 7, 7.0, Map.of());
        new com.fasterxml.jackson.databind.ObjectMapper().writeValue(statsFile.toFile(), initialData);

        StatsService stats = new StatsService(statsFile);
        stats.pruneOldBuckets();
        stats.save();

        StatsService reloaded = new StatsService(statsFile);
        List<DayActivity> activity = reloaded.getLast14DaysActivity();
        assertThat(activity).hasSize(14);

        // Check file content does not contain the 405-day old key
        String json = Files.readString(statsFile);
        assertThat(json).doesNotContain(oldDate.toString());
        assertThat(json).contains(recentDate.toString());
    }

    @Test
    void atomicWriteAndReadRoundTrip() throws Exception {
        Path statsFile = tempFolder.resolve("stats_atomic.json");
        StatsService stats = new StatsService(statsFile);

        WorkflowId wf = WorkflowId.random();
        RunRecord run = new RunRecord(
                RunId.random(),
                wf,
                "Atomic WF",
                Instant.now(),
                Instant.now().plusMillis(100),
                RunOutcome.SUCCEEDED,
                "Manual",
                List.of(new StepRecord(0, PluginId.of("delete-file"), "Delete file", ExecutionResult.Success.empty(), 20L))
        );

        stats.recordRun(run);
        assertThat(Files.exists(statsFile)).isTrue();

        // Ensure no leftover .tmp files
        try (var stream = Files.list(tempFolder)) {
            long tmpCount = stream.filter(p -> p.getFileName().toString().endsWith(".tmp")).count();
            assertThat(tmpCount).isEqualTo(0);
        }

        StatsService reloaded = new StatsService(statsFile);
        AggregateStats agg = reloaded.getAggregateStats(TimeRange.ALL_TIME);
        assertThat(agg.totalRuns()).isEqualTo(1);
        assertThat(agg.filesHandled()).isEqualTo(1);
    }

    @Test
    void corruptionRecoveryStartsCleanWithZeroStats() throws Exception {
        Path statsFile = tempFolder.resolve("stats_corrupt.json");
        Files.writeString(statsFile, "{ this is not valid json content @!$#%^ }");

        StatsService stats = new StatsService(statsFile);
        AggregateStats agg = stats.getAggregateStats(TimeRange.ALL_TIME);
        assertThat(agg.totalRuns()).isEqualTo(0);
        assertThat(agg.filesHandled()).isEqualTo(0);
        assertThat(agg.estimatedMinutesSaved()).isEqualTo(0.0);
    }

    @Test
    void undoRunReversalSubtractsStatsAccurately() {
        Path statsFile = tempFolder.resolve("stats_undo.json");
        StatsService stats = new StatsService(statsFile, 1.0);

        WorkflowId wf = WorkflowId.random();
        RunRecord run = new RunRecord(
                RunId.random(),
                wf,
                "Undo WF",
                Instant.now(),
                Instant.now().plusMillis(100),
                RunOutcome.SUCCEEDED,
                "Manual",
                List.of(
                        new StepRecord(0, PluginId.of("move-file"), "Move file", new ExecutionResult.Success(Map.of("movedTo", "/dest")), 20L),
                        new StepRecord(1, PluginId.of("rename-file"), "Rename file", new ExecutionResult.Success(Map.of("renamedTo", "/next")), 20L)
                )
        );

        // 1. Record run
        stats.recordRun(run);
        AggregateStats beforeUndo = stats.getAggregateStats(TimeRange.TODAY);
        assertThat(beforeUndo.totalRuns()).isEqualTo(1);
        assertThat(beforeUndo.succeededRuns()).isEqualTo(1);
        assertThat(beforeUndo.filesHandled()).isEqualTo(2);
        assertThat(beforeUndo.estimatedMinutesSaved()).isEqualTo(2.0);

        // 2. Perform Undo reversal
        stats.recordUndo(run);
        AggregateStats afterUndo = stats.getAggregateStats(TimeRange.TODAY);
        assertThat(afterUndo.totalRuns()).isEqualTo(0);
        assertThat(afterUndo.succeededRuns()).isEqualTo(0);
        assertThat(afterUndo.filesHandled()).isEqualTo(0);
        assertThat(afterUndo.estimatedMinutesSaved()).isEqualTo(0.0);
    }
}
