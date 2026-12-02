package com.deskweave.ui;

import com.deskweave.app.AppContext;
import com.deskweave.exception.DataAccessException;
import com.deskweave.io.HtmlReportExporter;
import com.deskweave.model.Booking;
import com.deskweave.model.BookingStatus;
import com.deskweave.model.CapacityRecommendation;
import com.deskweave.model.Severity;
import com.deskweave.model.User;
import com.deskweave.service.BookingExpiryService;
import com.deskweave.service.CapacityPlanningService;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.util.Duration;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;

/**
 * Facilities Capacity Planning dashboard with rule-based recommendations, analytics charts,
 * CSV/HTML exports, and live auto-expiry demo controls.
 */
public class CapacityPlannerView extends VBox implements RefreshableView {

    private static final DateTimeFormatter CLOCK_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AppContext context;
    private final User currentUser;
    private final BiConsumer<String, MainShellView.ToastType> toastNotifier;
    private final HtmlReportExporter htmlExporter = new HtmlReportExporter();

    private final ComboBox<String> lookbackBox = new ComboBox<>();
    private final Label windowLabel = new Label("Window: --");
    private final Button exportCsvBtn = new Button("Export CSV");
    private final Button exportHtmlBtn = new Button("Export HTML");

    private final Label activeSpacesKpi = new Label("0");
    private final Label bookingsKpi = new Label("0");
    private final Label avgUtilKpi = new Label("0.0%");
    private final Label noShowKpi = new Label("0.0%");
    private final Label recsKpi = new Label("0");

    private final ObservableList<CapacityRecommendation> recRows = FXCollections.observableArrayList();
    private final TableView<CapacityRecommendation> recsTable = new TableView<>(recRows);
    private final Label detailSeverityBadge = new Label();
    private final Label detailMetaLabel = new Label("Select a recommendation above to view full details.");
    private final Label detailSummaryValue = new Label("—");
    private final Label detailActionValue = new Label("—");

    private final CategoryAxis hourAxis = new CategoryAxis();
    private final NumberAxis demandAxis = new NumberAxis();
    private final BarChart<String, Number> hourlyBarChart = new BarChart<>(hourAxis, demandAxis);
    private final PieChart outcomesPieChart = new PieChart();

    private final ComboBox<String> offsetBox = new ComboBox<>();
    private final Label effectiveClockLabel = new Label();
    private final ObservableList<String> expiryFeedItems = FXCollections.observableArrayList();
    private final ListView<String> expiryFeedList = new ListView<>(expiryFeedItems);

    private CapacityPlanningService.CapacityReport currentReport;

    public CapacityPlannerView(AppContext context,
                               User currentUser,
                               BiConsumer<String, MainShellView.ToastType> toastNotifier) {
        this.context = Objects.requireNonNull(context, "context must not be null");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser must not be null");
        this.toastNotifier = Objects.requireNonNull(toastNotifier, "toastNotifier must not be null");
        setSpacing(14);
        buildUi();
    }

    private void buildUi() {
        Label pageTitle = new Label("Capacity Planner & Hygiene Controls");
        pageTitle.getStyleClass().add("page-title");

        Label subtitle = new Label("Mine historical utilization, no-show waste, and sizing mismatches across all workspaces.");
        subtitle.getStyleClass().add("muted-label");

        HBox toolbar = buildToolbar();
        HBox kpiStrip = buildKpiStrip();
        TabPane tabs = buildTabs();
        VBox.setVgrow(tabs, Priority.ALWAYS);

        getChildren().addAll(new VBox(2, pageTitle, subtitle), toolbar, kpiStrip, tabs);
    }

    private HBox buildToolbar() {
        lookbackBox.getItems().addAll("Last 7 Days", "Last 30 Days", "Last 90 Days");
        lookbackBox.setValue("Last 30 Days");
        lookbackBox.setOnAction(e -> runAnalysis(false));

        Button runBtn = new Button("Run Analysis");
        runBtn.getStyleClass().add("primary-btn");
        runBtn.setOnAction(e -> {
            runAnalysis(true);
            toastNotifier.accept("Capacity analysis updated", MainShellView.ToastType.SUCCESS);
        });

        exportCsvBtn.getStyleClass().add("secondary-btn");
        exportCsvBtn.setDisable(true);
        exportCsvBtn.setOnAction(e -> handleExportCsv());

        exportHtmlBtn.getStyleClass().add("secondary-btn");
        exportHtmlBtn.setDisable(true);
        exportHtmlBtn.setOnAction(e -> handleExportHtml());

        windowLabel.getStyleClass().add("muted-label");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox bar = new HBox(10,
                new Label("Lookback"), lookbackBox,
                windowLabel,
                spacer,
                runBtn, exportCsvBtn, exportHtmlBtn);
        bar.getStyleClass().add("card");
        bar.setPadding(new Insets(12, 16, 12, 16));
        bar.setAlignment(Pos.CENTER_LEFT);
        return bar;
    }

    private HBox buildKpiStrip() {
        return new HBox(12,
                kpiCard("Active Workspaces", activeSpacesKpi),
                kpiCard("Bookings Analyzed", bookingsKpi),
                kpiCard("Avg Utilization", avgUtilKpi),
                kpiCard("Overall No-Show", noShowKpi),
                kpiCard("Recommendations", recsKpi));
    }

    private VBox kpiCard(String title, Label valueLabel) {
        valueLabel.getStyleClass().add("kpi-value");
        Label lbl = new Label(title);
        lbl.getStyleClass().add("kpi-label");
        VBox box = new VBox(4, valueLabel, lbl);
        box.getStyleClass().add("kpi-card");
        HBox.setHgrow(box, Priority.ALWAYS);
        return box;
    }

    private TabPane buildTabs() {
        buildRecommendationsTable();
        VBox detailCard = buildRecommendationDetailCard();
        VBox recBox = new VBox(10, recsTable, detailCard);
        recBox.setPadding(new Insets(10, 0, 0, 0));
        VBox.setVgrow(recsTable, Priority.ALWAYS);

        Tab recsTab = new Tab("Recommendations", recBox);
        recsTab.setClosable(false);

        HBox chartsBox = buildChartsPane();
        Tab chartsTab = new Tab("Analytics Charts", chartsBox);
        chartsTab.setClosable(false);

        VBox expiryPane = buildExpiryDemoPane();
        Tab expiryTab = new Tab("Auto-Expiry & Demo Controls", expiryPane);
        expiryTab.setClosable(false);

        return new TabPane(recsTab, chartsTab, expiryTab);
    }

    private void buildRecommendationsTable() {
        TableColumn<CapacityRecommendation, Severity> sevCol = new TableColumn<>("Severity");
        sevCol.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().getSeverity()));
        sevCol.setPrefWidth(95);
        sevCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Severity severity, boolean empty) {
                super.updateItem(severity, empty);
                if (empty || severity == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                Label badge = new Label(severity.name());
                badge.getStyleClass().add(switch (severity) {
                    case HIGH -> "severity-high";
                    case MEDIUM -> "severity-medium";
                    case LOW -> "severity-low";
                });
                setGraphic(badge);
                setText(null);
            }
        });

        TableColumn<CapacityRecommendation, String> catCol = new TableColumn<>("Category");
        catCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().getCategory().name()));
        catCol.setPrefWidth(120);

        TableColumn<CapacityRecommendation, String> floorCol = new TableColumn<>("Floor");
        floorCol.setCellValueFactory(c -> new ReadOnlyStringWrapper("Floor " + c.getValue().getFloor()));
        floorCol.setPrefWidth(78);

        TableColumn<CapacityRecommendation, String> typeCol = new TableColumn<>("Type");
        typeCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().getWorkspaceType().name()));
        typeCol.setPrefWidth(78);

        TableColumn<CapacityRecommendation, String> metricCol = new TableColumn<>("Metric");
        metricCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(
                String.format("%.1f%%", c.getValue().getMetricValue() * 100.0)));
        metricCol.setPrefWidth(82);

        TableColumn<CapacityRecommendation, String> summaryCol = new TableColumn<>("Summary");
        summaryCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().getSummary()));
        summaryCol.setPrefWidth(270);
        installTooltipCellFactory(summaryCol);

        TableColumn<CapacityRecommendation, String> actionCol = new TableColumn<>("Suggested Action");
        actionCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().getSuggestedAction()));
        actionCol.setPrefWidth(290);
        installTooltipCellFactory(actionCol);

        recsTable.getColumns().setAll(List.of(
                sevCol, catCol, floorCol, typeCol, metricCol, summaryCol, actionCol));
        recsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        recsTable.setPlaceholder(new Label("No capacity issues detected for the selected window."));
        recsTable.getSelectionModel().selectedItemProperty()
                .addListener((obs, oldRec, newRec) -> updateDetailCard(newRec));
    }

    private void installTooltipCellFactory(TableColumn<CapacityRecommendation, String> column) {
        column.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String text, boolean empty) {
                super.updateItem(text, empty);
                if (empty || text == null || text.isBlank()) {
                    setText(null);
                    setTooltip(null);
                    return;
                }
                setText(text);
                Tooltip tooltip = new Tooltip(text);
                tooltip.setWrapText(true);
                tooltip.setMaxWidth(420);
                tooltip.setShowDelay(Duration.millis(200));
                setTooltip(tooltip);
            }
        });
    }

    private VBox buildRecommendationDetailCard() {
        Label heading = new Label("Selected Recommendation");
        heading.getStyleClass().add("section-title");

        detailSeverityBadge.setVisible(false);
        detailSeverityBadge.setManaged(false);
        detailMetaLabel.getStyleClass().add("muted-label");

        HBox header = new HBox(10, heading, detailSeverityBadge, detailMetaLabel);
        header.setAlignment(Pos.CENTER_LEFT);

        Label sumTitle = new Label("Summary");
        sumTitle.getStyleClass().add("muted-label");
        sumTitle.setStyle("-fx-font-weight: bold;");

        detailSummaryValue.setWrapText(true);
        detailSummaryValue.setMaxWidth(Double.MAX_VALUE);
        detailSummaryValue.setStyle("-fx-font-size: 13px; -fx-text-fill: #0f172a;");

        VBox summaryBox = new VBox(3, sumTitle, detailSummaryValue);
        HBox.setHgrow(summaryBox, Priority.ALWAYS);

        Label actTitle = new Label("Suggested Action");
        actTitle.getStyleClass().add("muted-label");
        actTitle.setStyle("-fx-font-weight: bold;");

        detailActionValue.setWrapText(true);
        detailActionValue.setMaxWidth(Double.MAX_VALUE);
        detailActionValue.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: #1d4ed8;");

        VBox actionBox = new VBox(3, actTitle, detailActionValue);
        HBox.setHgrow(actionBox, Priority.ALWAYS);

        HBox contentRow = new HBox(24, summaryBox, actionBox);
        summaryBox.prefWidthProperty().bind(contentRow.widthProperty().multiply(0.5));
        actionBox.prefWidthProperty().bind(contentRow.widthProperty().multiply(0.5));

        VBox card = new VBox(8, header, contentRow);
        card.getStyleClass().add("card");
        card.setPadding(new Insets(12, 16, 12, 16));
        return card;
    }

    private void updateDetailCard(CapacityRecommendation rec) {
        if (rec == null) {
            detailSeverityBadge.setVisible(false);
            detailSeverityBadge.setManaged(false);
            detailMetaLabel.setText("Select a recommendation above to view full details.");
            detailSummaryValue.setText("—");
            detailActionValue.setText("—");
            return;
        }
        detailSeverityBadge.setText(rec.getSeverity().name());
        detailSeverityBadge.getStyleClass().removeAll("severity-high", "severity-medium", "severity-low");
        detailSeverityBadge.getStyleClass().add(switch (rec.getSeverity()) {
            case HIGH -> "severity-high";
            case MEDIUM -> "severity-medium";
            case LOW -> "severity-low";
        });
        detailSeverityBadge.setVisible(true);
        detailSeverityBadge.setManaged(true);

        detailMetaLabel.setText(rec.getCategory().name()
                + "  •  Floor " + rec.getFloor() + " " + rec.getWorkspaceType().name()
                + "  •  Metric: " + String.format("%.1f%%", rec.getMetricValue() * 100.0));
        detailSummaryValue.setText(rec.getSummary());
        detailActionValue.setText(rec.getSuggestedAction());
    }

    private HBox buildChartsPane() {
        hourAxis.setLabel("Hour of Day");
        demandAxis.setLabel("Spaces");
        hourlyBarChart.setTitle("Peak Hourly Demand vs Active Inventory");
        hourlyBarChart.setAnimated(false);

        outcomesPieChart.setTitle("Booking Outcomes");
        outcomesPieChart.setAnimated(false);

        VBox barCard = new VBox(hourlyBarChart);
        barCard.getStyleClass().add("card");
        VBox.setVgrow(hourlyBarChart, Priority.ALWAYS);
        HBox.setHgrow(barCard, Priority.ALWAYS);

        VBox pieCard = new VBox(outcomesPieChart);
        pieCard.getStyleClass().add("card");
        pieCard.setPrefWidth(390);
        VBox.setVgrow(outcomesPieChart, Priority.ALWAYS);

        HBox row = new HBox(14, barCard, pieCard);
        row.setPadding(new Insets(10, 0, 0, 0));
        return row;
    }

    private VBox buildExpiryDemoPane() {
        offsetBox.getItems().addAll(
                "Real Time (+0 min)",
                "+20 min (Demo)",
                "+60 min (Demo)",
                "+120 min (Demo)",
                "+24 hours (Demo)");
        offsetBox.setValue(labelForOffset(context.getExpiryService().getSimulatedMinutesOffset()));
        offsetBox.setOnAction(e -> {
            context.getExpiryService().setSimulatedMinutesOffset(parseOffsetMinutes(offsetBox.getValue()));
            updateEffectiveClockLabel();
        });

        Button sweepBtn = new Button("Run Expiry Sweep Now");
        sweepBtn.getStyleClass().add("danger-btn");
        sweepBtn.setOnAction(e -> handleRunExpirySweep());

        effectiveClockLabel.getStyleClass().add("muted-label");
        updateEffectiveClockLabel();

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox controlsRow = new HBox(12,
                new Label("Simulated Clock Offset"), offsetBox,
                effectiveClockLabel,
                spacer,
                sweepBtn);
        controlsRow.setAlignment(Pos.CENTER_LEFT);

        Label feedTitle = new Label("Live Auto-Expiry & Completion Feed");
        feedTitle.getStyleClass().add("section-title");

        expiryFeedList.setPlaceholder(new Label("No bookings expired or completed in this session yet."));
        VBox.setVgrow(expiryFeedList, Priority.ALWAYS);

        VBox card = new VBox(12, controlsRow, feedTitle, expiryFeedList);
        card.getStyleClass().add("card");
        VBox.setVgrow(card, Priority.ALWAYS);

        VBox wrapper = new VBox(card);
        wrapper.setPadding(new Insets(10, 0, 0, 0));
        VBox.setVgrow(wrapper, Priority.ALWAYS);
        return wrapper;
    }

    @Override
    public void refreshData() {
        runAnalysis(false);
        refreshExpiryFeed();
    }

    private void runAnalysis(boolean persist) {
        int lookbackDays = parseLookbackDays();
        try {
            CapacityPlanningService.CapacityReport report = context.getCapacityPlanningService()
                    .generateReport(lookbackDays, persist);
            this.currentReport = report;

            windowLabel.setText("Window: " + report.fromDate() + " to " + report.toDate());
            activeSpacesKpi.setText(String.valueOf(report.totalActiveWorkspaces()));
            bookingsKpi.setText(String.valueOf(report.totalBookingsAnalyzed()));
            avgUtilKpi.setText(String.format("%.1f%%", report.averageUtilizationPct()));
            noShowKpi.setText(String.format("%.1f%%", report.overallNoShowPct()));
            recsKpi.setText(String.valueOf(report.recommendations().size()));

            recRows.setAll(report.recommendations());
            if (!recRows.isEmpty()) {
                recsTable.getSelectionModel().selectFirst();
                updateDetailCard(recRows.get(0));
            } else {
                updateDetailCard(null);
            }
            exportCsvBtn.setDisable(false);
            exportHtmlBtn.setDisable(false);

            List<Booking> bookings = context.getBookingService()
                    .findBookingsInRange(report.fromDate(), report.toDate());
            updateCharts(bookings, report.totalActiveWorkspaces());
        } catch (DataAccessException ex) {
            toastNotifier.accept("Failed to run capacity analysis", MainShellView.ToastType.ERROR);
            UiAlerts.showError("Database Error", ex.getMessage());
        }
    }

    private void updateCharts(List<Booking> bookings, int activeWorkspaceCount) {
        int openHour = context.getConfig().getOfficeOpen().getHour();
        int closeHour = context.getConfig().getOfficeClose().getHour();

        // Map (date -> (hour -> concurrent count)) to compute peak hourly demand across the window.
        Map<LocalDate, Map<Integer, Integer>> dailyHourCounts = new HashMap<>();
        int checkedInCompleted = 0;
        int confirmed = 0;
        int expired = 0;
        int cancelled = 0;

        for (Booking booking : bookings) {
            switch (booking.getStatus()) {
                case CHECKED_IN, COMPLETED -> checkedInCompleted++;
                case CONFIRMED -> confirmed++;
                case EXPIRED -> expired++;
                case CANCELLED -> cancelled++;
            }

            if (booking.getStatus() == BookingStatus.CANCELLED || booking.getStatus() == BookingStatus.EXPIRED) {
                continue;
            }
            LocalDate date = booking.getSlot().getDate();
            LocalTime start = booking.getSlot().getStartTime();
            LocalTime end = booking.getSlot().getEndTime();
            Map<Integer, Integer> hourCounts = dailyHourCounts.computeIfAbsent(date, ignored -> new HashMap<>());

            for (int h = openHour; h < closeHour; h++) {
                LocalTime binStart = LocalTime.of(h, 0);
                LocalTime binEnd = LocalTime.of(h + 1, 0);
                if (start.isBefore(binEnd) && binStart.isBefore(end)) {
                    hourCounts.merge(h, 1, Integer::sum);
                }
            }
        }

        XYChart.Series<String, Number> demandSeries = new XYChart.Series<>();
        demandSeries.setName("Peak Hourly Demand");
        XYChart.Series<String, Number> inventorySeries = new XYChart.Series<>();
        inventorySeries.setName("Active Inventory");

        for (int h = openHour; h < closeHour; h++) {
            String hourLabel = String.format("%02d:00", h);
            int peakForHour = 0;
            for (Map<Integer, Integer> dayMap : dailyHourCounts.values()) {
                peakForHour = Math.max(peakForHour, dayMap.getOrDefault(h, 0));
            }
            demandSeries.getData().add(new XYChart.Data<>(hourLabel, peakForHour));
            inventorySeries.getData().add(new XYChart.Data<>(hourLabel, activeWorkspaceCount));
        }

        hourlyBarChart.getData().setAll(List.of(demandSeries, inventorySeries));

        ObservableList<PieChart.Data> pieData = FXCollections.observableArrayList();
        if (checkedInCompleted > 0) {
            pieData.add(new PieChart.Data("Checked-In / Completed (" + checkedInCompleted + ")", checkedInCompleted));
        }
        if (confirmed > 0) {
            pieData.add(new PieChart.Data("Confirmed (" + confirmed + ")", confirmed));
        }
        if (expired > 0) {
            pieData.add(new PieChart.Data("Expired (" + expired + ")", expired));
        }
        if (cancelled > 0) {
            pieData.add(new PieChart.Data("Cancelled (" + cancelled + ")", cancelled));
        }
        outcomesPieChart.setData(pieData);
    }

    private void handleExportCsv() {
        if (currentReport == null) {
            UiAlerts.showWarning("No Report Available", "Run capacity analysis before exporting CSV.");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export Capacity Recommendations CSV");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files (*.csv)", "*.csv"));
        chooser.setInitialFileName("capacity_report_" + LocalDate.now() + ".csv");
        File target = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (target == null) {
            return;
        }

        try {
            context.getCsvBookingIO().exportRecommendations(currentReport.recommendations(), target.toPath());
            toastNotifier.accept("Exported CSV to " + target.getName(), MainShellView.ToastType.SUCCESS);
        } catch (IOException ex) {
            UiAlerts.showError("CSV Export Failed", ex.getMessage());
        }
    }

    private void handleExportHtml() {
        if (currentReport == null) {
            UiAlerts.showWarning("No Report Available", "Run capacity analysis before exporting HTML.");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export Printable HTML Report");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("HTML Files (*.html)", "*.html"));
        chooser.setInitialFileName("capacity_report_" + LocalDate.now() + ".html");
        File target = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (target == null) {
            return;
        }

        try {
            htmlExporter.exportReport(currentReport, target.toPath());
            toastNotifier.accept("Exported HTML report to " + target.getName(), MainShellView.ToastType.SUCCESS);
        } catch (IOException ex) {
            UiAlerts.showError("HTML Export Failed", ex.getMessage());
        }
    }

    private void handleRunExpirySweep() {
        try {
            BookingExpiryService.SweepResult result =
                    context.getExpiryService().runLifecycleSweep(currentUser.getUserId());
            refreshExpiryFeed();
            updateEffectiveClockLabel();
            runAnalysis(false);
            toastNotifier.accept(
                    "Lifecycle sweep: " + result.expired().size() + " expired, "
                            + result.completed().size() + " completed",
                    result.totalChanged() == 0 ? MainShellView.ToastType.INFO : MainShellView.ToastType.SUCCESS);
        } catch (DataAccessException ex) {
            UiAlerts.showError("Expiry Sweep Failed", ex.getMessage());
        }
    }

    private void refreshExpiryFeed() {
        expiryFeedItems.setAll(context.getExpiryService().getRecentExpiryFeed());
        updateEffectiveClockLabel();
    }

    private void updateEffectiveClockLabel() {
        effectiveClockLabel.setText("Effective Clock: "
                + context.getExpiryService().getEffectiveNow().format(CLOCK_FMT));
    }

    private int parseLookbackDays() {
        String selected = lookbackBox.getValue();
        if ("Last 7 Days".equals(selected)) {
            return 7;
        }
        if ("Last 90 Days".equals(selected)) {
            return 90;
        }
        return 30;
    }

    private static long parseOffsetMinutes(String label) {
        if (label == null || label.startsWith("Real Time")) {
            return 0L;
        }
        if (label.startsWith("+20")) {
            return 20L;
        }
        if (label.startsWith("+60")) {
            return 60L;
        }
        if (label.startsWith("+120")) {
            return 120L;
        }
        if (label.startsWith("+24")) {
            return 24 * 60L;
        }
        return 0L;
    }

    private static String labelForOffset(long minutes) {
        if (minutes == 20L) {
            return "+20 min (Demo)";
        }
        if (minutes == 60L) {
            return "+60 min (Demo)";
        }
        if (minutes == 120L) {
            return "+120 min (Demo)";
        }
        if (minutes == 24 * 60L) {
            return "+24 hours (Demo)";
        }
        return "Real Time (+0 min)";
    }
}
