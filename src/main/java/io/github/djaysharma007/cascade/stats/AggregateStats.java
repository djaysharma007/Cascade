package io.github.djaysharma007.cascade.stats;

/**
 * Aggregated run and productivity statistics across an evaluated time window.
 */
public record AggregateStats(
        long totalRuns,
        long succeededRuns,
        long failedRuns,
        long skippedRuns,
        double successRate,
        long filesHandled,
        double estimatedMinutesSaved
) {
    public static AggregateStats empty() {
        return new AggregateStats(0, 0, 0, 0, 0.0, 0, 0.0);
    }
}
