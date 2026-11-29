package io.github.djaysharma007.cascade.stats;

import io.github.djaysharma007.cascade.engine.RunOutcome;
import io.github.djaysharma007.cascade.engine.RunRecord;

import java.time.Instant;
import java.util.List;

public record WorkflowStats(
        String workflowId,
        String workflowName,
        long totalRuns,
        long succeededRuns,
        long failedRuns,
        long skippedRuns,
        double successRate,
        long filesHandled,
        double estimatedMinutesSaved,
        Instant lastRunTime,
        RunOutcome lastOutcome,
        List<DayActivity> dailyActivity,
        List<RunRecord> recentRuns
) {}
