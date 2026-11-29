package io.github.djaysharma007.cascade.ui.views;

import io.github.djaysharma007.cascade.core.PluginSpec;
import io.github.djaysharma007.cascade.core.RunId;
import io.github.djaysharma007.cascade.core.Workflow;
import io.github.djaysharma007.cascade.engine.EngineFacade;
import io.github.djaysharma007.cascade.engine.RunOutcome;
import io.github.djaysharma007.cascade.engine.RunRecord;
import io.github.djaysharma007.cascade.engine.WorkflowEngine;
import io.github.djaysharma007.cascade.plugins.BuiltinPlugins;
import io.github.djaysharma007.cascade.registry.PluginRegistry;
import io.github.djaysharma007.cascade.stats.StatsService;
import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class WorkflowStatsDialogTest {

    private static boolean platformStarted = false;

    @BeforeAll
    static synchronized void initPlatform() {
        if (!platformStarted) {
            try {
                Platform.startup(() -> {});
                Platform.setImplicitExit(false);
                platformStarted = true;
            } catch (IllegalStateException ignored) {
                Platform.setImplicitExit(false);
                platformStarted = true;
            }
        }
    }

    @Test
    void testWorkflowStatsDialogInitializationAndRendering(@TempDir Path tempDir) throws Exception {
        PluginRegistry registry = new PluginRegistry();
        BuiltinPlugins.registerAll(registry);
        WorkflowEngine engine = new WorkflowEngine(registry);
        EngineFacade facade = new EngineFacade(engine);

        Path statsFile = tempDir.resolve("dialog_stats.json");
        StatsService statsService = new StatsService(statsFile);

        Workflow wf = Workflow.builder()
                .name("Reports Workflow")
                .enabled(true)
                .trigger(PluginSpec.of("manual", Map.of()))
                .addAction(PluginSpec.of("print-message", Map.of("text", "Done")))
                .build();

        // Record a mock run
        RunRecord mockRun = new RunRecord(
                RunId.random(),
                wf.id(),
                wf.name(),
                Instant.now().minusSeconds(60),
                Instant.now(),
                RunOutcome.SUCCEEDED,
                "Manual",
                List.of()
        );
        statsService.recordRun(mockRun);

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<WorkflowStatsDialog> dialogRef = new AtomicReference<>();
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        Platform.runLater(() -> {
            try {
                WorkflowStatsDialog dialog = new WorkflowStatsDialog(wf, statsService, facade);
                dialogRef.set(dialog);
            } catch (Throwable t) {
                errorRef.set(t);
            } finally {
                latch.countDown();
            }
        });

        boolean awaited = latch.await(20, TimeUnit.SECONDS);
        assertThat(errorRef.get()).isNull();
        assertThat(awaited).isTrue();

        WorkflowStatsDialog dialog = dialogRef.get();
        assertThat(dialog).isNotNull();
        assertThat(dialog.getTitle()).contains("Reports Workflow");
        assertThat(dialog.getDialogPane().getContent()).isNotNull();
    }
}
