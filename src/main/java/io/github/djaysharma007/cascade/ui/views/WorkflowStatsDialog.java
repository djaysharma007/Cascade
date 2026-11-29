package io.github.djaysharma007.cascade.ui.views;

import io.github.djaysharma007.cascade.core.Workflow;
import io.github.djaysharma007.cascade.engine.EngineFacade;
import io.github.djaysharma007.cascade.engine.RunRecord;
import io.github.djaysharma007.cascade.stats.DayActivity;
import io.github.djaysharma007.cascade.stats.StatsService;
import io.github.djaysharma007.cascade.stats.WorkflowStats;
import io.github.djaysharma007.cascade.ui.components.UiMotion;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;

/**
 * Modal dialog presenting detailed per-workflow statistics:
 * KPI metrics, 14-day custom activity bar chart, and recent execution history.
 */
public final class WorkflowStatsDialog extends Dialog<Void> {

    private static final DateTimeFormatter DAY_FORMAT = DateTimeFormatter.ofPattern("dd MMM");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    private final Workflow workflow;
    private final StatsService statsService;
    private final EngineFacade facade;

    public WorkflowStatsDialog(Workflow workflow, StatsService statsService, EngineFacade facade) {
        this.workflow = Objects.requireNonNull(workflow);
        this.statsService = Objects.requireNonNull(statsService);
        this.facade = Objects.requireNonNull(facade);

        setTitle("Workflow Statistics - " + workflow.name());
        buildUI();
    }

    private void buildUI() {
        VBox root = new VBox(20);
        root.setPadding(new Insets(24));
        root.setPrefWidth(720);
        root.getStyleClass().addAll("dialog-pane", "paper-card");

        // Header
        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);

        VBox titleBox = new VBox(4);
        Label title = new Label(workflow.name());
        title.getStyleClass().add("section-title");
        Label subtitle = new Label("Execution metrics, activity trends, and recent outcomes.");
        subtitle.getStyleClass().add("secondary-text");
        titleBox.getChildren().addAll(title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button closeBtn = new Button("Close");
        closeBtn.getStyleClass().addAll("button", "button-secondary");
        UiMotion.animateHover(closeBtn);
        closeBtn.setOnAction(e -> close());

        header.getChildren().addAll(titleBox, spacer, closeBtn);

        // Fetch stats
        List<RunRecord> allRuns = facade.getRuns();
        WorkflowStats stats = statsService.getWorkflowStats(workflow.id(), workflow.name(), allRuns);

        // KPI Cards Row
        HBox kpiRow = new HBox(12);
        VBox card1 = createKpiCard("Total runs", String.valueOf(stats.totalRuns()), stats.succeededRuns() + " succeeded");
        VBox card2 = createKpiCard("Success rate", stats.totalRuns() > 0 ? String.format("%.0f%%", stats.successRate()) : "—", stats.failedRuns() + " failed");
        VBox card3 = createKpiCard("Files handled", String.valueOf(stats.filesHandled()), "File ops completed");
        VBox card4 = createKpiCard("Time saved", formatTimeSaved(stats.estimatedMinutesSaved()), "Estimated time saved");

        HBox.setHgrow(card1, Priority.ALWAYS);
        HBox.setHgrow(card2, Priority.ALWAYS);
        HBox.setHgrow(card3, Priority.ALWAYS);
        HBox.setHgrow(card4, Priority.ALWAYS);
        kpiRow.getChildren().addAll(card1, card2, card3, card4);

        // 14-Day Activity Bar Chart
        VBox chartSection = create14DayChart(stats.dailyActivity());

        // Last 10 Runs Section
        VBox runsSection = createRecentRunsSection(stats.recentRuns());

        root.getChildren().addAll(header, kpiRow, chartSection, runsSection);

        ScrollPane scroll = new ScrollPane(root);
        scroll.setFitToWidth(true);
        scroll.setPrefHeight(620);
        scroll.getStyleClass().add("scroll-pane");

        getDialogPane().setContent(scroll);
        getDialogPane().getStylesheets().addAll(
                Objects.requireNonNull(getClass().getResource("/theme/cascade.css")).toExternalForm()
        );
    }

    private VBox createKpiCard(String labelText, String valText, String contextText) {
        VBox card = new VBox(4);
        card.getStyleClass().addAll("card", "stat-card");
        card.setPadding(new Insets(12));

        Label label = new Label(labelText);
        label.getStyleClass().add("stat-label");

        Label val = new Label(valText);
        val.getStyleClass().add("stat-value");

        Label context = new Label(contextText);
        context.getStyleClass().add("stat-context");

        card.getChildren().addAll(label, val, context);
        return card;
    }

    private VBox create14DayChart(List<DayActivity> activities) {
        VBox section = new VBox(10);
        section.getStyleClass().add("card");
        section.setPadding(new Insets(16));

        Label sectionTitle = new Label("14-Day Execution Activity");
        sectionTitle.getStyleClass().add("section-title");

        HBox chartRow = new HBox(8);
        chartRow.setAlignment(Pos.BOTTOM_CENTER);
        chartRow.setPrefHeight(120);

        long maxCount = 1;
        for (DayActivity da : activities) {
            if (da.totalRuns() > maxCount) {
                maxCount = da.totalRuns();
            }
        }

        LocalDate today = LocalDate.now();

        for (DayActivity da : activities) {
            VBox col = new VBox(4);
            col.setAlignment(Pos.BOTTOM_CENTER);
            HBox.setHgrow(col, Priority.ALWAYS);

            Label countLabel = new Label(da.totalRuns() > 0 ? String.valueOf(da.totalRuns()) : "");
            countLabel.setStyle("-fx-font-family: 'IBM Plex Sans'; -fx-font-size: 10px; -fx-text-fill: -color-ink-muted;");

            double barHeight = da.totalRuns() > 0
                    ? Math.max(8.0, ((double) da.totalRuns() / maxCount) * 75.0)
                    : 3.0;

            Rectangle bar = new Rectangle(18, barHeight);
            bar.setArcWidth(4);
            bar.setArcHeight(4);

            if (da.date().equals(today)) {
                // Today's highlight: copper token
                bar.setFill(Color.web("#B77457"));
            } else if (da.totalRuns() > 0) {
                // Normal days with runs: sand token
                bar.setFill(Color.web("#D9BC9A"));
            } else {
                // Zero activity bar: subtle cream/sand fill
                bar.setFill(Color.web("#EEE7DB"));
            }

            Label dateLabel = new Label(da.date().equals(today) ? "Today" : da.date().format(DAY_FORMAT));
            dateLabel.setStyle("-fx-font-family: 'IBM Plex Sans'; -fx-font-size: 9px; -fx-text-fill: -color-ink-muted;");

            col.getChildren().addAll(countLabel, bar, dateLabel);
            chartRow.getChildren().add(col);
        }

        section.getChildren().addAll(sectionTitle, chartRow);
        return section;
    }

    private VBox createRecentRunsSection(List<RunRecord> recentRuns) {
        VBox section = new VBox(10);
        section.getStyleClass().add("card");
        section.setPadding(new Insets(16));

        Label sectionTitle = new Label("Recent Executions (Last 10)");
        sectionTitle.getStyleClass().add("section-title");

        VBox list = new VBox(6);
        if (recentRuns.isEmpty()) {
            Label empty = new Label("No execution history recorded for this workflow.");
            empty.getStyleClass().add("caption-text");
            list.getChildren().add(empty);
        } else {
            for (RunRecord run : recentRuns) {
                HBox row = new HBox(12);
                row.setAlignment(Pos.CENTER_LEFT);
                row.setPadding(new Insets(6, 10, 6, 10));
                row.setStyle("-fx-background-color: -color-paper; -fx-border-color: -color-sand; -fx-border-radius: 6; -fx-background-radius: 6;");

                Label outcomeChip = new Label(run.outcome().name());
                outcomeChip.getStyleClass().add("status-chip");
                if (run.outcome() == io.github.djaysharma007.cascade.engine.RunOutcome.SUCCEEDED) {
                    outcomeChip.getStyleClass().add("status-chip-running");
                } else if (run.outcome() == io.github.djaysharma007.cascade.engine.RunOutcome.FAILED) {
                    outcomeChip.getStyleClass().add("status-chip-failed");
                } else {
                    outcomeChip.getStyleClass().add("status-chip-stopped");
                }

                Label timeLabel = new Label(TIME_FORMAT.format(run.startedAt()));
                timeLabel.getStyleClass().add("body-text");

                String durationStr = "—";
                if (run.completedAt() != null) {
                    long millis = Duration.between(run.startedAt(), run.completedAt()).toMillis();
                    durationStr = millis < 1000 ? millis + " ms" : String.format("%.2f s", millis / 1000.0);
                }
                Label durationLabel = new Label(durationStr);
                durationLabel.getStyleClass().add("secondary-text");

                Region sp = new Region();
                HBox.setHgrow(sp, Priority.ALWAYS);

                Label stepsLabel = new Label(run.steps().size() + " step(s)");
                stepsLabel.getStyleClass().add("caption-text");

                row.getChildren().addAll(outcomeChip, timeLabel, durationLabel, sp, stepsLabel);
                list.getChildren().add(row);
            }
        }

        section.getChildren().addAll(sectionTitle, list);
        return section;
    }

    private String formatTimeSaved(double minutes) {
        if (minutes < 1.0) {
            return "< 1 min";
        }
        if (minutes < 60.0) {
            return String.format("%.0f min", minutes);
        }
        double hours = minutes / 60.0;
        return String.format("%.1f hr", hours);
    }
}
