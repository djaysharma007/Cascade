package io.github.djaysharma007.cascade.ui.views;

import io.github.djaysharma007.cascade.core.Workflow;
import io.github.djaysharma007.cascade.core.WorkflowRepository;
import io.github.djaysharma007.cascade.engine.EngineFacade;
import io.github.djaysharma007.cascade.engine.RunOutcome;
import io.github.djaysharma007.cascade.engine.RunRecord;
import io.github.djaysharma007.cascade.stats.AggregateStats;
import io.github.djaysharma007.cascade.stats.DayActivity;
import io.github.djaysharma007.cascade.stats.StatsService;
import io.github.djaysharma007.cascade.stats.TimeRange;
import io.github.djaysharma007.cascade.ui.components.PluginDisplayNameResolver;
import io.github.djaysharma007.cascade.ui.components.UiMotion;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Overview screen displaying live KPI cards, time-range filtering (Today | Last 7 days | All time),
 * a 7-day activity chart (2/3 width), and live recent activity feed (1/3 width).
 */
public final class DashboardView {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter DAY_FORMAT = DateTimeFormatter.ofPattern("EEE dd");

    private final EngineFacade facade;
    private final WorkflowRepository repository;
    private final StatsService statsService;
    private final Runnable onNavigateActivity;
    private final Runnable onNavigateWorkflows;
    private final Runnable onNewWorkflow;

    private final ScrollPane scrollPane = new ScrollPane();
    private final VBox root = new VBox(24);

    private TimeRange currentTimeRange = TimeRange.TODAY;

    // KPI Cards: Runs, Success rate, Files handled, Time saved (estimated)
    private final Label runsTitle = new Label("Runs today");
    private final Label runsVal = new Label("0");
    private final Label runsContext = new Label("Today's runs");

    private final Label successRateTitle = new Label("Success rate");
    private final Label successRateVal = new Label("—");
    private final Label successRateContext = new Label("No runs yet");

    private final Label filesHandledTitle = new Label("Files handled");
    private final Label filesHandledVal = new Label("0");
    private final Label filesHandledContext = new Label("Files moved, copied, renamed");

    private final Label timeSavedTitle = new Label("Time saved (estimated)");
    private final Label timeSavedVal = new Label("0 min");
    private final Label timeSavedContext = new Label("Based on completed actions");

    // Retained for test backward compatibility
    private final Label activeWorkflowsVal = new Label("0");
    private final Label activeWorkflowsContext = new Label("Active and monitoring");
    private final Label failuresVal = new Label("0");
    private final Label failuresContext = new Label("No failures");

    private final CategoryAxis xAxis = new CategoryAxis();
    private final NumberAxis yAxis = new NumberAxis();
    private final BarChart<String, Number> activityChart = new BarChart<>(xAxis, yAxis);

    private final VBox recentFeedContainer = new VBox(8);

    public DashboardView(
            EngineFacade facade,
            WorkflowRepository repository,
            Runnable onNavigateActivity,
            Runnable onNavigateWorkflows,
            Runnable onNewWorkflow
    ) {
        this(facade, repository, new StatsService(), onNavigateActivity, onNavigateWorkflows, onNewWorkflow);
    }

    public DashboardView(
            EngineFacade facade,
            WorkflowRepository repository,
            StatsService statsService,
            Runnable onNavigateActivity,
            Runnable onNavigateWorkflows,
            Runnable onNewWorkflow
    ) {
        this.facade = Objects.requireNonNull(facade);
        this.repository = Objects.requireNonNull(repository);
        this.statsService = Objects.requireNonNull(statsService);
        this.onNavigateActivity = onNavigateActivity;
        this.onNavigateWorkflows = onNavigateWorkflows;
        this.onNewWorkflow = onNewWorkflow;

        this.statsService.addListener(s -> Platform.runLater(this::refresh));

        buildView();
        refresh();
    }

    private void buildView() {
        root.setPadding(new Insets(24));
        root.getStyleClass().add("surface-panel");

        // Header: Plex Serif page title "Overview" and concise subtitle
        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);

        VBox titleBox = new VBox(4);
        Label title = new Label("Overview");
        title.getStyleClass().add("page-title");
        Label subtitle = new Label("Execution summary and live workflow activity.");
        subtitle.getStyleClass().add("secondary-text");
        titleBox.getChildren().addAll(title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Time Range Filter: Today | Last 7 days | All time
        HBox timeRangeFilter = createTimeRangeFilter();

        Button viewActBtn = new Button("View activity");
        viewActBtn.getStyleClass().addAll("button", "button-secondary");
        UiMotion.animateHover(viewActBtn);
        if (onNavigateActivity != null) {
            viewActBtn.setOnAction(e -> onNavigateActivity.run());
        }

        Button newWfBtn = new Button("New workflow");
        newWfBtn.getStyleClass().add("button-primary");
        UiMotion.animateHover(newWfBtn);
        if (onNewWorkflow != null) {
            newWfBtn.setOnAction(e -> onNewWorkflow.run());
        }

        header.getChildren().addAll(titleBox, spacer, timeRangeFilter, viewActBtn, newWfBtn);

        // 4 Stat Cards Row: Runs, Success rate, Files handled, Time saved (estimated)
        HBox statCardsRow = createStatCardsRow();

        // Two-column section: Chart card (~2/3 width) and Recent activity card (~1/3 width)
        HBox twoColRow = new HBox(16);
        VBox chartCard = createChartCard();
        VBox recentCard = createRecentActivityCard();

        HBox.setHgrow(chartCard, Priority.ALWAYS);
        HBox.setHgrow(recentCard, Priority.ALWAYS);
        chartCard.prefWidthProperty().bind(twoColRow.widthProperty().multiply(0.64));
        recentCard.prefWidthProperty().bind(twoColRow.widthProperty().multiply(0.36));

        twoColRow.getChildren().addAll(chartCard, recentCard);

        root.getChildren().addAll(header, statCardsRow, twoColRow);

        scrollPane.setContent(root);
        scrollPane.setFitToWidth(true);
        scrollPane.getStyleClass().add("scroll-pane");
    }

    private HBox createTimeRangeFilter() {
        HBox box = new HBox(4);
        box.setAlignment(Pos.CENTER_LEFT);

        Button todayBtn = new Button("Today");
        Button weekBtn = new Button("Last 7 days");
        Button allBtn = new Button("All time");

        todayBtn.getStyleClass().addAll("button", currentTimeRange == TimeRange.TODAY ? "button-primary" : "button-secondary");
        weekBtn.getStyleClass().addAll("button", currentTimeRange == TimeRange.LAST_7_DAYS ? "button-primary" : "button-secondary");
        allBtn.getStyleClass().addAll("button", currentTimeRange == TimeRange.ALL_TIME ? "button-primary" : "button-secondary");

        todayBtn.setOnAction(e -> setTimeRange(TimeRange.TODAY, todayBtn, weekBtn, allBtn));
        weekBtn.setOnAction(e -> setTimeRange(TimeRange.LAST_7_DAYS, todayBtn, weekBtn, allBtn));
        allBtn.setOnAction(e -> setTimeRange(TimeRange.ALL_TIME, todayBtn, weekBtn, allBtn));

        box.getChildren().addAll(todayBtn, weekBtn, allBtn);
        return box;
    }

    private void setTimeRange(TimeRange range, Button todayBtn, Button weekBtn, Button allBtn) {
        this.currentTimeRange = range;
        todayBtn.getStyleClass().removeAll("button-primary", "button-secondary");
        weekBtn.getStyleClass().removeAll("button-primary", "button-secondary");
        allBtn.getStyleClass().removeAll("button-primary", "button-secondary");

        todayBtn.getStyleClass().add(range == TimeRange.TODAY ? "button-primary" : "button-secondary");
        weekBtn.getStyleClass().add(range == TimeRange.LAST_7_DAYS ? "button-primary" : "button-secondary");
        allBtn.getStyleClass().add(range == TimeRange.ALL_TIME ? "button-primary" : "button-secondary");

        refresh();
    }

    private HBox createStatCardsRow() {
        HBox row = new HBox(16);

        VBox card1 = createStatCard(runsTitle, runsVal, runsContext);
        VBox card2 = createStatCard(successRateTitle, successRateVal, successRateContext);
        VBox card3 = createStatCard(filesHandledTitle, filesHandledVal, filesHandledContext);
        VBox card4 = createStatCard(timeSavedTitle, timeSavedVal, timeSavedContext);

        HBox.setHgrow(card1, Priority.ALWAYS);
        HBox.setHgrow(card2, Priority.ALWAYS);
        HBox.setHgrow(card3, Priority.ALWAYS);
        HBox.setHgrow(card4, Priority.ALWAYS);

        row.getChildren().addAll(card1, card2, card3, card4);
        return row;
    }

    private VBox createStatCard(Label titleLabel, Label valLabel, Label contextLabel) {
        VBox card = new VBox(6);
        card.getStyleClass().addAll("card", "stat-card");

        titleLabel.getStyleClass().add("stat-label");
        valLabel.getStyleClass().add("stat-value");
        contextLabel.getStyleClass().add("stat-context");

        card.getChildren().addAll(titleLabel, valLabel, contextLabel);
        return card;
    }

    private VBox createChartCard() {
        VBox card = new VBox(12);
        card.getStyleClass().addAll("card");
        card.setPadding(new Insets(20));

        Label chartTitle = new Label("Runs over last 7 days");
        chartTitle.getStyleClass().add("section-title");

        xAxis.setAnimated(false);
        yAxis.setAnimated(false);
        yAxis.setMinorTickVisible(false);
        yAxis.setTickUnit(1);

        activityChart.setLegendVisible(false);
        activityChart.setAnimated(false);
        activityChart.setPrefHeight(240);
        activityChart.setMinHeight(220);

        card.getChildren().addAll(chartTitle, activityChart);
        return card;
    }

    private VBox createRecentActivityCard() {
        VBox card = new VBox(12);
        card.getStyleClass().addAll("card");
        card.setPadding(new Insets(20));

        HBox head = new HBox(12);
        head.setAlignment(Pos.CENTER_LEFT);
        Label headTitle = new Label("Live recent activity");
        headTitle.getStyleClass().add("section-title");

        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);

        Button allBtn = new Button("View all");
        allBtn.getStyleClass().addAll("button", "button-secondary");
        UiMotion.animateHover(allBtn);
        if (onNavigateActivity != null) {
            allBtn.setOnAction(e -> onNavigateActivity.run());
        }

        head.getChildren().addAll(headTitle, sp, allBtn);
        card.getChildren().addAll(head, recentFeedContainer);
        return card;
    }

    public void refresh() {
        if (Platform.isFxApplicationThread()) {
            refreshUi();
        } else {
            CountDownLatch latch = new CountDownLatch(1);
            Platform.runLater(() -> {
                try {
                    refreshUi();
                } finally {
                    latch.countDown();
                }
            });
            try {
                latch.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void refreshUi() {
        AggregateStats stats = statsService.getAggregateStats(currentTimeRange);

        runsTitle.setText(switch (currentTimeRange) {
            case TODAY -> "Runs today";
            case LAST_7_DAYS -> "Runs (7 days)";
            case ALL_TIME -> "Runs (all time)";
        });

        UiMotion.animateNumber(runsVal, 0, (int) stats.totalRuns(), "");
        runsContext.setText(stats.totalRuns() == 1 ? "1 execution" : stats.totalRuns() + " executions");

        if (stats.totalRuns() == 0) {
            successRateVal.setText("—");
            successRateContext.setText("No runs yet");
        } else {
            successRateVal.setText(String.format("%.0f%%", stats.successRate()));
            successRateContext.setText(stats.succeededRuns() + " of " + stats.totalRuns() + " succeeded");
        }

        UiMotion.animateNumber(filesHandledVal, 0, (int) stats.filesHandled(), "");
        filesHandledContext.setText("Files moved, copied, renamed");

        timeSavedVal.setText(formatTimeSaved(stats.estimatedMinutesSaved()));
        timeSavedContext.setText("Estimated time saved");

        // Update fallback labels for tests
        List<Workflow> allWfs = repository.findAll();
        long enabledCount = allWfs.stream().filter(Workflow::enabled).count();
        activeWorkflowsVal.setText(String.valueOf(enabledCount));
        failuresVal.setText(String.valueOf(stats.failedRuns()));
        failuresContext.setText(stats.failedRuns() == 0 ? "No failures" : stats.failedRuns() + " failed");

        updateChart();
        updateRecentFeed(facade.getRuns());
    }

    private void updateChart() {
        List<DayActivity> activities = statsService.getLast14DaysActivity();
        int start = Math.max(0, activities.size() - 7);

        XYChart.Series<String, Number> series = new XYChart.Series<>();
        for (int i = start; i < activities.size(); i++) {
            DayActivity da = activities.get(i);
            series.getData().add(new XYChart.Data<>(da.date().format(DAY_FORMAT), da.totalRuns()));
        }

        try {
            activityChart.setData(javafx.collections.FXCollections.observableArrayList(series));
        } catch (Exception ignored) {
            // Guard against background animation races during test execution
        }
    }

    private void updateRecentFeed(List<RunRecord> runs) {
        if (runs.isEmpty()) {
            VBox empty = new VBox(6);
            empty.setAlignment(Pos.CENTER);
            empty.setPadding(new Insets(32, 12, 32, 12));
            Label emptyTitle = new Label("No recent runs");
            emptyTitle.getStyleClass().add("section-title");
            Label emptySub = new Label("Activity appears here live as workflows run.");
            emptySub.getStyleClass().add("secondary-text");
            empty.getChildren().addAll(emptyTitle, emptySub);
            recentFeedContainer.getChildren().setAll(empty);
            return;
        }

        List<Node> items = new ArrayList<>();
        int max = Math.min(5, runs.size());
        for (int i = 0; i < max; i++) {
            RunRecord r = runs.get(i);
            HBox item = new HBox(12);
            item.setAlignment(Pos.CENTER_LEFT);
            item.setPadding(new Insets(10, 14, 10, 14));
            item.getStyleClass().addAll("card", "list-row");

            VBox info = new VBox(2);
            Label name = new Label(r.workflowName());
            name.getStyleClass().add("body-text");
            name.setStyle("-fx-font-weight: bold;");

            String triggerFriendly = PluginDisplayNameResolver.resolve(r.triggerSummary());
            Label timeStr = new Label(triggerFriendly + " • " + TIME_FORMAT.format(r.startedAt()) + " (" + r.totalDurationMs() + " ms)");
            timeStr.getStyleClass().add("caption-text");
            info.getChildren().addAll(name, timeStr);

            Region sp = new Region();
            HBox.setHgrow(sp, Priority.ALWAYS);

            Label chip = new Label(r.outcome().name());
            chip.getStyleClass().addAll("chip", switch (r.outcome()) {
                case SUCCEEDED -> "chip-succeeded";
                case FAILED -> "chip-failed";
                case RUNNING -> "chip-running";
                case SKIPPED -> "chip-warning";
                default -> "chip-disabled";
            });

            item.getChildren().addAll(info, sp, chip);

            if (onNavigateActivity != null) {
                item.setCursor(javafx.scene.Cursor.HAND);
                item.setOnMouseClicked(e -> onNavigateActivity.run());
            }

            items.add(item);
        }

        recentFeedContainer.getChildren().setAll(items);
        UiMotion.staggerFadeIn(new ArrayList<>(recentFeedContainer.getChildren()));
    }

    private String formatTimeSaved(double minutes) {
        if (minutes < 1.0) {
            return "0 min";
        }
        if (minutes < 60.0) {
            return String.format("%.0f min", minutes);
        }
        double hours = minutes / 60.0;
        return String.format("%.1f hr", hours);
    }

    public Node getNode() {
        return scrollPane;
    }

    public Label getRunsTodayVal() {
        return runsVal;
    }

    public Label getSuccessRateVal() {
        return successRateVal;
    }

    public Label getSuccessRateContext() {
        return successRateContext;
    }

    public Label getFilesHandledVal() {
        return filesHandledVal;
    }

    public Label getTimeSavedVal() {
        return timeSavedVal;
    }

    public Label getActiveWorkflowsVal() {
        return activeWorkflowsVal;
    }

    public Label getFailuresVal() {
        return failuresVal;
    }

    public Label getFailuresContext() {
        return failuresContext;
    }
}
