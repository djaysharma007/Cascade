package io.github.djaysharma007.cascade.ui.views;

import io.github.djaysharma007.cascade.core.PluginSpec;
import io.github.djaysharma007.cascade.core.Tag;
import io.github.djaysharma007.cascade.core.Workflow;
import io.github.djaysharma007.cascade.core.WorkflowRepository;
import io.github.djaysharma007.cascade.engine.EngineFacade;
import io.github.djaysharma007.cascade.engine.WorkflowEngine;
import io.github.djaysharma007.cascade.plugins.BuiltinPlugins;
import io.github.djaysharma007.cascade.registry.PluginRegistry;
import io.github.djaysharma007.cascade.stats.StatsService;
import io.github.djaysharma007.cascade.storage.JsonWorkflowRepository;
import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class WorkflowsViewTest {

    private static boolean platformStarted = false;

    @BeforeAll
    static synchronized void initPlatform() {
        if (!platformStarted) {
            try {
                Platform.startup(() -> {});
                platformStarted = true;
            } catch (IllegalStateException ignored) {
                platformStarted = true;
            }
        }
    }

    @Test
    void testWorkflowsViewSearchFilteringAndSorting(@TempDir Path tempDir) {
        PluginRegistry registry = new PluginRegistry();
        BuiltinPlugins.registerAll(registry);
        WorkflowRepository repo = new JsonWorkflowRepository(tempDir);
        WorkflowEngine engine = new WorkflowEngine(registry);
        EngineFacade facade = new EngineFacade(engine);

        Workflow wf1 = Workflow.builder()
                .name("Finance Invoices")
                .trigger(PluginSpec.of("manual", Map.of()))
                .addAction(PluginSpec.of("print-message", Map.of("text", "invoice")))
                .addTag(Tag.of("Finance"))
                .build();

        Workflow wf2 = Workflow.builder()
                .name("Daily Backup")
                .trigger(PluginSpec.of("timer", Map.of("intervalSeconds", 3600)))
                .addAction(PluginSpec.of("print-message", Map.of("text", "backup")))
                .addTag(Tag.of("Maintenance"))
                .build();

        repo.save(wf1);
        repo.save(wf2);
        facade.registerWorkflow(wf1);
        facade.registerWorkflow(wf2);

        AtomicBoolean newWf = new AtomicBoolean(false);
        StatsService statsService = new StatsService(tempDir.resolve("stats_dir").resolve("stats.json"));
        WorkflowsView view = new WorkflowsView(facade, repo, statsService, () -> newWf.set(true), wf -> {});

        assertThat(view.getNode()).isNotNull();
        assertThat(view.getResultCountLabel().getText()).isEqualTo("2 of 2 workflows");

        // Filter by text search
        view.getSearchField().setText("Finance");
        view.refresh();
        assertThat(view.getResultCountLabel().getText()).isEqualTo("1 of 2 workflows");

        // Clear filter
        view.getSearchField().setText("");
        view.refresh();
        assertThat(view.getResultCountLabel().getText()).isEqualTo("2 of 2 workflows");

        // Filter by Tag
        view.getTagFilterCombo().setValue("maintenance (1)");
        view.refresh();
        assertThat(view.getResultCountLabel().getText()).isEqualTo("1 of 2 workflows");

        // No matches state
        view.getSearchField().setText("NonExistentTerm");
        view.refresh();
        assertThat(view.getResultCountLabel().getText()).isEqualTo("0 of 2 workflows");
    }
}
