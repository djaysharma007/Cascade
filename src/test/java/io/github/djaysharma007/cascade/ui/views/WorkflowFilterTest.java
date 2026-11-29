package io.github.djaysharma007.cascade.ui.views;

import io.github.djaysharma007.cascade.core.PluginSpec;
import io.github.djaysharma007.cascade.core.Tag;
import io.github.djaysharma007.cascade.core.Workflow;
import io.github.djaysharma007.cascade.core.WorkflowId;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class WorkflowFilterTest {

    @Test
    void filtersByNameTagsAndPluginDisplayNames() {
        Workflow wf1 = Workflow.builder()
                .name("Move Downloads")
                .trigger(PluginSpec.of("file-created", Map.of()))
                .addAction(PluginSpec.of("move-file", Map.of()))
                .addTag(Tag.of("Finance"))
                .updatedAt(Instant.parse("2026-11-20T10:00:00Z"))
                .build();

        Workflow wf2 = Workflow.builder()
                .name("Clean Desktop")
                .trigger(PluginSpec.of("manual", Map.of()))
                .addAction(PluginSpec.of("delete-file", Map.of()))
                .addTag(Tag.of("Maintenance"))
                .updatedAt(Instant.parse("2026-11-25T10:00:00Z"))
                .build();

        Workflow wf3 = Workflow.builder()
                .name("Hourly Heartbeat")
                .trigger(PluginSpec.of("timer", Map.of()))
                .addAction(PluginSpec.of("print-message", Map.of()))
                .addTag(Tag.of("finance"))
                .addTag(Tag.of("audit"))
                .updatedAt(Instant.parse("2026-11-28T10:00:00Z"))
                .build();

        List<Workflow> list = List.of(wf1, wf2, wf3);

        // 1. Filter by Name query
        List<Workflow> nameFiltered = WorkflowFilter.filter(list, "clean", "All", WorkflowFilter.SortOption.NAME, Map.of());
        assertThat(nameFiltered).containsExactly(wf2);

        // 2. Filter by Tag query
        List<Workflow> tagQueryFiltered = WorkflowFilter.filter(list, "audit", "All", WorkflowFilter.SortOption.NAME, Map.of());
        assertThat(tagQueryFiltered).containsExactly(wf3);

        // 3. Filter by Plugin display name (e.g. "Move to Recycle Bin" matches delete-file)
        List<Workflow> actionDisplayFiltered = WorkflowFilter.filter(list, "recycle bin", "All", WorkflowFilter.SortOption.NAME, Map.of());
        assertThat(actionDisplayFiltered).containsExactly(wf2);

        // 4. Tag dropdown filter
        List<Workflow> tagDropdownFiltered = WorkflowFilter.filter(list, "", "finance", WorkflowFilter.SortOption.NAME, Map.of());
        assertThat(tagDropdownFiltered).containsExactly(wf3, wf1);

        // 5. Tag counts
        Map<String, Integer> counts = WorkflowFilter.countTags(list);
        assertThat(counts.get("finance")).isEqualTo(2);
        assertThat(counts.get("maintenance")).isEqualTo(1);
        assertThat(counts.get("audit")).isEqualTo(1);
    }

    @Test
    void sortsByNameLastRunAndRecentlyEdited() {
        Instant t1 = Instant.parse("2026-11-20T10:00:00Z");
        Instant t2 = Instant.parse("2026-11-25T10:00:00Z");
        Instant t3 = Instant.parse("2026-11-28T10:00:00Z");

        Workflow wfA = Workflow.builder()
                .name("Alpha")
                .trigger(PluginSpec.of("manual", Map.of()))
                .addAction(PluginSpec.of("print-message", Map.of()))
                .updatedAt(t1)
                .build();

        Workflow wfB = Workflow.builder()
                .name("Beta")
                .trigger(PluginSpec.of("manual", Map.of()))
                .addAction(PluginSpec.of("print-message", Map.of()))
                .updatedAt(t3)
                .build();

        Workflow wfC = Workflow.builder()
                .name("Gamma")
                .trigger(PluginSpec.of("manual", Map.of()))
                .addAction(PluginSpec.of("print-message", Map.of()))
                .updatedAt(t2)
                .build();

        List<Workflow> list = List.of(wfC, wfA, wfB);

        // Sort by NAME
        List<Workflow> byName = WorkflowFilter.filter(list, "", "All", WorkflowFilter.SortOption.NAME, Map.of());
        assertThat(byName).containsExactly(wfA, wfB, wfC);

        // Sort by RECENTLY_EDITED (newest first)
        List<Workflow> byEdited = WorkflowFilter.filter(list, "", "All", WorkflowFilter.SortOption.RECENTLY_EDITED, Map.of());
        assertThat(byEdited).containsExactly(wfB, wfC, wfA);

        // Sort by LAST_RUN (newest first, unrun at end)
        Map<WorkflowId, Instant> lastRuns = Map.of(
                wfA.id(), Instant.parse("2026-11-29T12:00:00Z"),
                wfC.id(), Instant.parse("2026-11-29T08:00:00Z")
                // wfB was never run
        );
        List<Workflow> byLastRun = WorkflowFilter.filter(list, "", "All", WorkflowFilter.SortOption.LAST_RUN, lastRuns);
        assertThat(byLastRun).containsExactly(wfA, wfC, wfB);
    }
}
