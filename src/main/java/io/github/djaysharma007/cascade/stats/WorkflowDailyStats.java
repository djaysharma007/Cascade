package io.github.djaysharma007.cascade.stats;

public record WorkflowDailyStats(
        String workflowId,
        String workflowName,
        long runsTotal,
        long runsSucceeded,
        long runsFailed,
        long runsSkipped,
        long filesHandled,
        double estimatedMinutesSaved,
        String lastRunTime,
        String lastOutcome
) {}
