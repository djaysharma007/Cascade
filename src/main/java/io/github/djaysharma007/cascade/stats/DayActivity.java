package io.github.djaysharma007.cascade.stats;

import java.time.LocalDate;

public record DayActivity(
        LocalDate date,
        long totalRuns,
        long succeededRuns,
        long failedRuns
) {}
