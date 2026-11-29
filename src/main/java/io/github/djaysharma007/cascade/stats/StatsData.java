package io.github.djaysharma007.cascade.stats;

import java.util.HashMap;
import java.util.Map;

public record StatsData(
        int schemaVersion,
        Map<String, DayBucket> dailyBuckets,
        long cumulativeRunsTotal,
        long cumulativeRunsSucceeded,
        long cumulativeRunsFailed,
        long cumulativeRunsSkipped,
        long cumulativeFilesHandled,
        double cumulativeEstimatedMinutesSaved,
        Map<String, WorkflowSummary> cumulativeWorkflows
) {
    public static StatsData empty() {
        return new StatsData(1, new HashMap<>(), 0, 0, 0, 0, 0, 0.0, new HashMap<>());
    }
}
