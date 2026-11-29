package io.github.djaysharma007.cascade.stats;

import java.util.HashMap;
import java.util.Map;

public record DayBucket(
        String date,
        long runsTotal,
        long runsSucceeded,
        long runsFailed,
        long runsSkipped,
        long filesHandled,
        double estimatedMinutesSaved,
        Map<String, WorkflowDailyStats> workflowStats
) {
    public static DayBucket of(String date) {
        return new DayBucket(date, 0, 0, 0, 0, 0, 0.0, new HashMap<>());
    }
}
