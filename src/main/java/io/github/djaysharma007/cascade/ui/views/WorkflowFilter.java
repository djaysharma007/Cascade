package io.github.djaysharma007.cascade.ui.views;

import io.github.djaysharma007.cascade.core.Tag;
import io.github.djaysharma007.cascade.core.Workflow;
import io.github.djaysharma007.cascade.core.WorkflowId;
import io.github.djaysharma007.cascade.ui.components.PluginDisplayNameResolver;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Pure, tested filter and sorter for workflows list.
 */
public final class WorkflowFilter {

    public enum SortOption {
        NAME("Name"),
        LAST_RUN("Last run"),
        RECENTLY_EDITED("Recently edited");

        private final String displayName;

        SortOption(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }

        public static SortOption fromDisplayName(String name) {
            for (SortOption opt : values()) {
                if (opt.displayName.equalsIgnoreCase(name)) {
                    return opt;
                }
            }
            return NAME;
        }
    }

    private WorkflowFilter() {
    }

    /**
     * Filters and sorts workflows according to search text, selected tag, and sort order.
     *
     * @param workflows source workflows, never null
     * @param query search text matching name, tags, trigger name, or action names
     * @param selectedTag tag filter ("All" or specific tag name)
     * @param sortOption sort ordering
     * @param lastRunMap mapping from WorkflowId to last run timestamp
     * @return filtered and sorted list of workflows
     */
    public static List<Workflow> filter(
            List<Workflow> workflows,
            String query,
            String selectedTag,
            SortOption sortOption,
            Map<WorkflowId, Instant> lastRunMap
    ) {
        Objects.requireNonNull(workflows, "workflows must not be null");
        SortOption sort = sortOption != null ? sortOption : SortOption.NAME;
        Map<WorkflowId, Instant> lastRuns = lastRunMap != null ? lastRunMap : Map.of();
        String q = query != null ? query.trim().toLowerCase(Locale.ROOT) : "";
        String tagFilter = selectedTag != null ? selectedTag.trim().toLowerCase(Locale.ROOT) : "all";

        return workflows.stream()
                .filter(wf -> matchesTag(wf, tagFilter))
                .filter(wf -> matchesQuery(wf, q))
                .sorted(createComparator(sort, lastRuns))
                .toList();
    }

    private static boolean matchesTag(Workflow wf, String tagFilter) {
        if (tagFilter.isEmpty() || "all".equals(tagFilter) || "all tags".equals(tagFilter)) {
            return true;
        }
        for (Tag tag : wf.tags()) {
            if (tag.value().equalsIgnoreCase(tagFilter)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesQuery(Workflow wf, String query) {
        if (query.isEmpty()) {
            return true;
        }

        // 1. Workflow Name
        if (wf.name().toLowerCase(Locale.ROOT).contains(query)) {
            return true;
        }

        // 2. Tags
        for (Tag tag : wf.tags()) {
            if (tag.value().contains(query)) {
                return true;
            }
        }

        // 3. Trigger display name
        String triggerName = PluginDisplayNameResolver.resolve(wf.trigger().pluginId().value()).toLowerCase(Locale.ROOT);
        if (triggerName.contains(query) || wf.trigger().pluginId().value().contains(query)) {
            return true;
        }

        // 4. Action display names
        for (var action : wf.actions()) {
            String actName = PluginDisplayNameResolver.resolve(action.pluginId().value()).toLowerCase(Locale.ROOT);
            if (actName.contains(query) || action.pluginId().value().contains(query)) {
                return true;
            }
        }

        return false;
    }

    private static Comparator<Workflow> createComparator(SortOption sort, Map<WorkflowId, Instant> lastRuns) {
        return switch (sort) {
            case NAME -> Comparator.comparing(wf -> wf.name().toLowerCase(Locale.ROOT));
            case LAST_RUN -> (w1, w2) -> {
                Instant t1 = lastRuns.get(w1.id());
                Instant t2 = lastRuns.get(w2.id());
                if (t1 == null && t2 == null) {
                    return w1.name().compareToIgnoreCase(w2.name());
                }
                if (t1 == null) {
                    return 1; // Unrun workflows at bottom
                }
                if (t2 == null) {
                    return -1;
                }
                int cmp = t2.compareTo(t1); // Newest first
                return cmp != 0 ? cmp : w1.name().compareToIgnoreCase(w2.name());
            };
            case RECENTLY_EDITED -> (w1, w2) -> {
                Instant t1 = w1.updatedAt();
                Instant t2 = w2.updatedAt();
                int cmp = t2.compareTo(t1); // Newest first
                return cmp != 0 ? cmp : w1.name().compareToIgnoreCase(w2.name());
            };
        };
    }

    /**
     * Computes distinct tags with workflow count for dropdown presentation.
     *
     * @param workflows source workflows
     * @return map from tag string to count of workflows possessing that tag
     */
    public static Map<String, Integer> countTags(List<Workflow> workflows) {
        Objects.requireNonNull(workflows, "workflows must not be null");
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Workflow wf : workflows) {
            for (Tag tag : wf.tags()) {
                counts.put(tag.value(), counts.getOrDefault(tag.value(), 0) + 1);
            }
        }
        return counts;
    }
}
