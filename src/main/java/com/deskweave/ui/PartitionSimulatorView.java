package com.deskweave.ui;

import com.deskweave.app.AppContext;
import com.deskweave.engine.PartitionResult;
import com.deskweave.exception.DataAccessException;
import com.deskweave.exception.InvalidTimeSlotException;
import com.deskweave.model.Booking;
import com.deskweave.model.BookingRequest;
import com.deskweave.model.BookingStatus;
import com.deskweave.model.CapacitySimulationSnapshot;
import com.deskweave.model.Workspace;
import com.deskweave.model.WorkspaceType;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.stage.FileChooser;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

/**
 * Interactive Interval Partitioning simulator supporting DB demand, CSV import,
 * {@code .dws} binary snapshot save/load, and a Gantt room-track timeline.
 */
public class PartitionSimulatorView extends VBox implements RefreshableView {

    public record AssignmentRow(
            String space,
            String requestId,
            String requester,
            String timeSlot,
            int attendees,
            String status,
            String notes
    ) {
    }

    private static final Color[] HONORED_PALETTE = {
            Color.web("#2563eb"),
            Color.web("#0284c7"),
            Color.web("#0d9488"),
            Color.web("#4f46e5")
    };
    private static final Color OVERFLOW_COLOR = Color.web("#dc2626");

    private final AppContext context;
    private final BiConsumer<String, MainShellView.ToastType> toastNotifier;

    private final DatePicker datePicker = new DatePicker(LocalDate.now());
    private final ComboBox<WorkspaceType> typeBox = new ComboBox<>();
    private final ComboBox<String> floorBox = new ComboBox<>();
    private final Label sourceStatusLabel = new Label("No requests loaded yet.");
    private final Button saveSnapBtn = new Button("Save Snapshot (.dws)");
    private final Button exportCsvBtn = new Button("Export Result CSV");

    private final Label requestsKpi = new Label("0");
    private final Label inventoryKpi = new Label("0");
    private final Label minRoomsKpi = new Label("0");
    private final Label deficitKpi = new Label("0");
    private final Label peakTimeKpi = new Label("--");

    private final ObservableList<AssignmentRow> assignmentRows = FXCollections.observableArrayList();
    private final TableView<AssignmentRow> assignmentsTable = new TableView<>(assignmentRows);
    private final ObservableList<String> overflowItems = FXCollections.observableArrayList();
    private final ListView<String> overflowList = new ListView<>(overflowItems);
    private final Canvas ganttCanvas = new Canvas(820, 260);

    private List<BookingRequest> loadedRequests = Collections.emptyList();
    private PartitionResult currentResult;
    private CapacitySimulationSnapshot loadedSnapshot;

    public PartitionSimulatorView(AppContext context,
                                  BiConsumer<String, MainShellView.ToastType> toastNotifier) {
        this.context = Objects.requireNonNull(context, "context must not be null");
        this.toastNotifier = Objects.requireNonNull(toastNotifier, "toastNotifier must not be null");
        setSpacing(14);
        buildUi();
    }

    private void buildUi() {
        Label pageTitle = new Label("Interval Partitioning Simulator");
        pageTitle.getStyleClass().add("page-title");

        Label subtitle = new Label("Compute minimum physical rooms needed via min-heap partitioning and flag overflow demand.");
        subtitle.getStyleClass().add("muted-label");

        VBox controlsCard = buildControlsCard();
        HBox kpiStrip = buildKpiStrip();
        TabPane resultsTabs = buildResultsTabs();
        VBox.setVgrow(resultsTabs, Priority.ALWAYS);

        getChildren().addAll(new VBox(2, pageTitle, subtitle), controlsCard, kpiStrip, resultsTabs);
    }

    private VBox buildControlsCard() {
        typeBox.getItems().addAll(WorkspaceType.ROOM, WorkspaceType.DESK);
        typeBox.setValue(WorkspaceType.ROOM);

        floorBox.getItems().addAll("All Floors", "Floor 1", "Floor 2", "Floor 3");
        floorBox.setValue("All Floors");

        Button loadDbBtn = new Button("Load DB Bookings");
        loadDbBtn.getStyleClass().add("secondary-btn");
        loadDbBtn.setOnAction(e -> handleLoadFromDb());

        Button importCsvBtn = new Button("Import CSV");
        importCsvBtn.getStyleClass().add("secondary-btn");
        importCsvBtn.setOnAction(e -> handleImportCsv());

        Button runBtn = new Button("Run Partitioning");
        runBtn.getStyleClass().add("primary-btn");
        runBtn.setOnAction(e -> handleRunPartitioning());

        Region spacer1 = new Region();
        HBox.setHgrow(spacer1, Priority.ALWAYS);

        HBox row1 = new HBox(10,
                new Label("Date"), datePicker,
                new Label("Type"), typeBox,
                new Label("Floor"), floorBox,
                spacer1,
                loadDbBtn, importCsvBtn, runBtn);
        row1.setAlignment(Pos.CENTER_LEFT);

        saveSnapBtn.getStyleClass().add("secondary-btn");
        saveSnapBtn.setDisable(true);
        saveSnapBtn.setOnAction(e -> handleSaveSnapshot());

        Button loadSnapBtn = new Button("Load Snapshot (.dws)");
        loadSnapBtn.getStyleClass().add("secondary-btn");
        loadSnapBtn.setOnAction(e -> handleLoadSnapshot());

        exportCsvBtn.getStyleClass().add("secondary-btn");
        exportCsvBtn.setDisable(true);
        exportCsvBtn.setOnAction(e -> handleExportCsv());

        Button clearBtn = new Button("Clear");
        clearBtn.getStyleClass().add("secondary-btn");
        clearBtn.setOnAction(e -> handleClear());

        sourceStatusLabel.getStyleClass().add("muted-label");

        Region spacer2 = new Region();
        HBox.setHgrow(spacer2, Priority.ALWAYS);

        HBox row2 = new HBox(10,
                sourceStatusLabel,
                spacer2,
                saveSnapBtn, loadSnapBtn, exportCsvBtn, clearBtn);
        row2.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(10, row1, row2);
        card.getStyleClass().add("card");
        card.setPadding(new Insets(12, 16, 12, 16));
        return card;
    }

    private HBox buildKpiStrip() {
        return new HBox(12,
                kpiCard("Requests Loaded", requestsKpi),
                kpiCard("Physical Inventory", inventoryKpi),
                kpiCard("Min Rooms Needed", minRoomsKpi),
                kpiCard("Room Deficit", deficitKpi),
                kpiCard("Peak Concurrency", peakTimeKpi));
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

    private TabPane buildResultsTabs() {
        buildAssignmentsTable();
        buildOverflowList();

        VBox overflowCard = new VBox(8,
                sectionLabel("Flagged Overflow Requests"),
                overflowList);
        overflowCard.getStyleClass().add("card");
        overflowCard.setPrefWidth(330);
        overflowCard.setMinWidth(280);
        VBox.setVgrow(overflowList, Priority.ALWAYS);

        HBox.setHgrow(assignmentsTable, Priority.ALWAYS);
        HBox split = new HBox(14, assignmentsTable, overflowCard);
        split.setPadding(new Insets(10, 0, 0, 0));

        Tab assignmentsTab = new Tab("Room Assignments & Overflow", split);
        assignmentsTab.setClosable(false);

        ScrollPane canvasScroll = new ScrollPane(ganttCanvas);
        canvasScroll.setFitToHeight(false);
        canvasScroll.setFitToWidth(false);
        canvasScroll.setStyle("-fx-background-color: #ffffff; -fx-border-color: #e2e8f0; -fx-border-radius: 8;");
        VBox ganttWrapper = new VBox(8,
                sectionLabel("Room-Track Gantt Timeline (Blue/Teal = Honored, Crimson = Overflow)"),
                canvasScroll);
        ganttWrapper.setPadding(new Insets(10, 0, 0, 0));
        VBox.setVgrow(canvasScroll, Priority.ALWAYS);

        Tab ganttTab = new Tab("Gantt Timeline", ganttWrapper);
        ganttTab.setClosable(false);

        TabPane tabPane = new TabPane(assignmentsTab, ganttTab);
        renderEmptyGantt();
        return tabPane;
    }

    private void buildAssignmentsTable() {
        TableColumn<AssignmentRow, String> spaceCol = new TableColumn<>("Assigned Space");
        spaceCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().space()));
        spaceCol.setPrefWidth(165);

        TableColumn<AssignmentRow, String> reqIdCol = new TableColumn<>("Req ID");
        reqIdCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().requestId()));
        reqIdCol.setPrefWidth(82);

        TableColumn<AssignmentRow, String> requesterCol = new TableColumn<>("Requester");
        requesterCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().requester()));
        requesterCol.setPrefWidth(130);

        TableColumn<AssignmentRow, String> slotCol = new TableColumn<>("Time Slot");
        slotCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().timeSlot()));
        slotCol.setPrefWidth(115);

        TableColumn<AssignmentRow, Integer> attCol = new TableColumn<>("Attendees");
        attCol.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().attendees()));
        attCol.setPrefWidth(80);

        TableColumn<AssignmentRow, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().status()));
        statusCol.setPrefWidth(95);
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String status, boolean empty) {
                super.updateItem(status, empty);
                getStyleClass().removeAll("overflow-cell", "honored-cell");
                if (empty || status == null) {
                    setText(null);
                    return;
                }
                setText(status);
                getStyleClass().add("OVERFLOW".equals(status) ? "overflow-cell" : "honored-cell");
            }
        });

        TableColumn<AssignmentRow, String> notesCol = new TableColumn<>("Notes");
        notesCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().notes()));
        notesCol.setPrefWidth(160);

        assignmentsTable.getColumns().setAll(List.of(
                spaceCol, reqIdCol, requesterCol, slotCol, attCol, statusCol, notesCol));
        assignmentsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        assignmentsTable.setPlaceholder(new Label("Load DB bookings, import a CSV, or load a .dws snapshot to simulate."));
    }

    private void buildOverflowList() {
        overflowList.setPlaceholder(new Label("No overflow. All requests fit current inventory."));
        overflowList.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().remove("overflow-cell");
                if (empty || item == null) {
                    setText(null);
                    return;
                }
                setText(item);
                getStyleClass().add("overflow-cell");
            }
        });
    }

    @Override
    public void refreshData() {
        refreshFloorOptions();
        if (currentResult != null) {
            handleRunPartitioning();
        }
    }

    private void refreshFloorOptions() {
        try {
            String previous = floorBox.getValue();
            List<Integer> floors = context.getWorkspaceService().listAll().stream()
                    .map(Workspace::getFloor)
                    .distinct()
                    .sorted()
                    .toList();
            List<String> items = new ArrayList<>();
            items.add("All Floors");
            for (Integer f : floors) {
                items.add("Floor " + f);
            }
            floorBox.getItems().setAll(items);
            if (previous != null && items.contains(previous)) {
                floorBox.setValue(previous);
            } else {
                floorBox.setValue("All Floors");
            }
        } catch (DataAccessException ex) {
            // Keep existing floor choices if DB is temporarily unreachable.
        }
    }

    private void handleLoadFromDb() {
        LocalDate date = datePicker.getValue();
        if (date == null) {
            UiAlerts.showWarning("Missing Date", "Select a target date before loading bookings.");
            return;
        }
        WorkspaceType targetType = typeBox.getValue();
        Integer targetFloor = parseSelectedFloor();

        try {
            Map<Integer, Workspace> wsIndex = context.getWorkspaceService().indexById();
            List<Booking> bookings = context.getBookingService().findBookingsInRange(date, date);
            List<BookingRequest> converted = new ArrayList<>();
            for (Booking booking : bookings) {
                if (booking.getStatus() == BookingStatus.CANCELLED || booking.getStatus() == BookingStatus.EXPIRED) {
                    continue;
                }
                Workspace ws = wsIndex.get(booking.getWorkspaceId());
                if (ws == null || ws.getWorkspaceType() != targetType) {
                    continue;
                }
                if (targetFloor != null && ws.getFloor() != targetFloor) {
                    continue;
                }
                converted.add(new BookingRequest(
                        "BK-" + booking.getBookingId(),
                        "User#" + booking.getUserId(),
                        ws.getWorkspaceType(),
                        ws.getFloor(),
                        booking.getAttendeeCount(),
                        booking.getSlot(),
                        booking.getNotes()));
            }
            loadedRequests = converted;
            loadedSnapshot = null;
            sourceStatusLabel.setText("Loaded " + converted.size() + " DB booking(s) for " + date);
            handleRunPartitioning();
        } catch (DataAccessException ex) {
            UiAlerts.showError("Database Error", ex.getMessage());
        }
    }

    private void handleImportCsv() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Import Demand CSV");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files (*.csv)", "*.csv"));
        Path sampleDir = Path.of("sample-data");
        if (Files.isDirectory(sampleDir)) {
            chooser.setInitialDirectory(sampleDir.toFile());
        }
        File selected = chooser.showOpenDialog(getScene() != null ? getScene().getWindow() : null);
        if (selected == null) {
            return;
        }

        try {
            List<BookingRequest> imported = context.getCsvBookingIO().importRequests(selected.toPath());
            loadedRequests = imported;
            loadedSnapshot = null;
            syncFiltersFromImportedRequests(imported);
            sourceStatusLabel.setText("Imported " + imported.size() + " request(s) from " + selected.getName());
            toastNotifier.accept("Imported " + imported.size() + " CSV request(s)", MainShellView.ToastType.SUCCESS);
            handleRunPartitioning();
        } catch (IOException | InvalidTimeSlotException | IllegalArgumentException ex) {
            UiAlerts.showError("CSV Import Failed", ex.getMessage());
        }
    }

    private void syncFiltersFromImportedRequests(List<BookingRequest> imported) {
        if (imported.isEmpty()) {
            return;
        }
        Set<LocalDate> dates = imported.stream()
                .map(r -> r.getSlot().getDate())
                .collect(Collectors.toSet());
        if (dates.size() == 1) {
            datePicker.setValue(dates.iterator().next());
        }

        Set<WorkspaceType> types = imported.stream()
                .map(BookingRequest::getWorkspaceType)
                .collect(Collectors.toSet());
        if (types.size() == 1) {
            typeBox.setValue(types.iterator().next());
        }

        syncFloorFilterFromRequests(imported);
    }

    private void syncFloorFilterFromRequests(List<BookingRequest> requests) {
        Set<Integer> floors = requests.stream()
                .flatMap(r -> r.getPreferredFloor().stream())
                .collect(Collectors.toSet());
        if (floors.size() == 1 && requests.stream().allMatch(r -> r.getPreferredFloor().isPresent())) {
            String label = "Floor " + floors.iterator().next();
            if (!floorBox.getItems().contains(label)) {
                floorBox.getItems().add(label);
            }
            floorBox.setValue(label);
        } else {
            floorBox.setValue("All Floors");
        }
    }

    private void handleRunPartitioning() {
        WorkspaceType targetType = typeBox.getValue();
        Integer targetFloor = parseSelectedFloor();

        List<BookingRequest> requestsToRun = loadedRequests.stream()
                .filter(r -> r.getWorkspaceType() == targetType)
                .filter(r -> targetFloor == null
                        || r.getPreferredFloor().map(f -> f.equals(targetFloor)).orElse(true))
                .toList();

        try {
            List<Workspace> activeInventory = context.getWorkspaceService().listActive().stream()
                    .filter(ws -> ws.getWorkspaceType() == targetType)
                    .filter(ws -> targetFloor == null || ws.getFloor() == targetFloor)
                    .toList();

            PartitionResult result = context.getPartitioningEngine().partition(requestsToRun, activeInventory);
            this.currentResult = result;
            this.loadedSnapshot = null;

            displayPartitionResult(result, requestsToRun.size());
        } catch (InvalidTimeSlotException | DataAccessException ex) {
            UiAlerts.showError("Partitioning Failed", ex.getMessage());
        }
    }

    private void displayPartitionResult(PartitionResult result, int requestCount) {
        updateKpis(
                requestCount,
                result.getActualInventoryCount(),
                result.getMinRoomsNeeded(),
                result.getRoomDeficit(),
                result.getPeakConcurrencyTime().orElse(null));

        List<AssignmentRow> rows = new ArrayList<>();
        result.getHonoredAssignments().forEach((ws, reqs) -> {
            for (BookingRequest req : reqs) {
                rows.add(toAssignmentRow(ws.getDisplayName(), req, "HONORED"));
            }
        });
        for (BookingRequest overflow : result.getFlaggedOverflowRequests()) {
            rows.add(toAssignmentRow("UNASSIGNED (Overflow)", overflow, "OVERFLOW"));
        }
        assignmentRows.setAll(rows);

        List<String> flaggedLines = result.getFlaggedOverflowRequests().stream()
                .map(PartitionSimulatorView::formatOverflowLine)
                .toList();
        overflowItems.setAll(flaggedLines);

        Map<String, List<BookingRequest>> ganttTracks = new LinkedHashMap<>();
        result.getHonoredAssignments().forEach((ws, reqs) -> ganttTracks.put(ws.getDisplayName(), reqs));
        int trackPos = 1;
        for (Map.Entry<Integer, List<BookingRequest>> entry : result.getVirtualTrackAssignments().entrySet()) {
            if (trackPos > result.getActualInventoryCount()) {
                ganttTracks.put("Overflow Track #" + entry.getKey(), entry.getValue());
            }
            trackPos++;
        }
        renderGanttTimeline(ganttTracks, result.getActualInventoryCount());
    }

    private void displaySnapshot(CapacitySimulationSnapshot snapshot) {
        this.loadedSnapshot = snapshot;
        this.currentResult = null;
        this.loadedRequests = snapshot.getAllRequests();

        if (snapshot.getTargetDate() != null) {
            datePicker.setValue(snapshot.getTargetDate());
        }
        typeBox.setValue(snapshot.getWorkspaceType());
        syncFloorFilterFromRequests(snapshot.getAllRequests());

        updateKpis(
                snapshot.getAllRequests().size(),
                snapshot.getPhysicalInventoryCount(),
                snapshot.getMinRoomsNeeded(),
                snapshot.getRoomDeficit(),
                snapshot.getPeakConcurrencyTime());

        Set<String> flaggedIds = snapshot.getFlaggedRequests().stream()
                .map(BookingRequest::getRequestId)
                .collect(Collectors.toSet());

        List<AssignmentRow> rows = new ArrayList<>();
        snapshot.getRoomAssignments().forEach((spaceLabel, reqs) -> {
            boolean trackOverflow = spaceLabel.startsWith("Overflow Track");
            for (BookingRequest req : reqs) {
                boolean isOverflow = trackOverflow || flaggedIds.contains(req.getRequestId());
                rows.add(toAssignmentRow(
                        isOverflow ? "UNASSIGNED (" + spaceLabel + ")" : spaceLabel,
                        req,
                        isOverflow ? "OVERFLOW" : "HONORED"));
            }
        });
        assignmentRows.setAll(rows);

        overflowItems.setAll(snapshot.getFlaggedRequests().stream()
                .map(PartitionSimulatorView::formatOverflowLine)
                .toList());

        renderGanttTimeline(snapshot.getRoomAssignments(), snapshot.getPhysicalInventoryCount());
        sourceStatusLabel.setText("Loaded snapshot '" + snapshot.getSnapshotName()
                + "' (" + snapshot.getAllRequests().size() + " requests)");
    }

    private void handleSaveSnapshot() {
        if (currentResult == null && loadedSnapshot == null) {
            UiAlerts.showWarning("Nothing to Save", "Run a simulation first before saving a .dws snapshot.");
            return;
        }

        TextInputDialog nameDialog = new TextInputDialog("Peak-Simulation-" + LocalDate.now());
        UiAlerts.configureDialog(nameDialog);
        nameDialog.setTitle("Save Simulation Snapshot");
        nameDialog.setHeaderText("Name this .dws scenario snapshot");
        nameDialog.setContentText("Snapshot Name:");
        Optional<String> nameOpt = nameDialog.showAndWait();
        if (nameOpt.isEmpty() || nameOpt.get().isBlank()) {
            return;
        }

        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save .dws Snapshot");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("DeskWeave Snapshot (*.dws)", "*.dws"));
        chooser.setInitialFileName(nameOpt.get().trim().replaceAll("\\s+", "_") + ".dws");
        File target = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (target == null) {
            return;
        }

        try {
            CapacitySimulationSnapshot snapshot = currentResult != null
                    ? currentResult.toSnapshot(nameOpt.get().trim(), typeBox.getValue())
                    : new CapacitySimulationSnapshot(
                    nameOpt.get().trim(),
                    loadedSnapshot.getCreatedAt(),
                    loadedSnapshot.getTargetDate(),
                    loadedSnapshot.getWorkspaceType(),
                    loadedSnapshot.getPhysicalInventoryCount(),
                    loadedSnapshot.getMinRoomsNeeded(),
                    loadedSnapshot.getRoomDeficit(),
                    loadedSnapshot.getPeakConcurrencyTime(),
                    loadedSnapshot.getAllRequests(),
                    loadedSnapshot.getFlaggedRequests(),
                    loadedSnapshot.getRoomAssignments());

            context.getSnapshotSerializer().saveSnapshot(snapshot, target.toPath());
            toastNotifier.accept("Saved snapshot to " + target.getName(), MainShellView.ToastType.SUCCESS);
        } catch (IOException ex) {
            UiAlerts.showError("Snapshot Save Failed", ex.getMessage());
        }
    }

    private void handleLoadSnapshot() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Load .dws Snapshot");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("DeskWeave Snapshot (*.dws)", "*.dws"));
        File selected = chooser.showOpenDialog(getScene() != null ? getScene().getWindow() : null);
        if (selected == null) {
            return;
        }

        try {
            CapacitySimulationSnapshot snapshot = context.getSnapshotSerializer().loadSnapshot(selected.toPath());
            displaySnapshot(snapshot);
            toastNotifier.accept("Loaded snapshot '" + snapshot.getSnapshotName() + "'", MainShellView.ToastType.INFO);
        } catch (IOException | ClassNotFoundException ex) {
            UiAlerts.showError("Snapshot Load Failed", ex.getMessage());
        }
    }

    private void handleExportCsv() {
        if (currentResult == null) {
            UiAlerts.showWarning("No Live Simulation", "Run Interval Partitioning first to export a CSV result.");
            return;
        }

        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export Partitioning Result CSV");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files (*.csv)", "*.csv"));
        chooser.setInitialFileName("partition_result_" + LocalDate.now() + ".csv");
        File target = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (target == null) {
            return;
        }

        try {
            context.getCsvBookingIO().exportPartitionResult(currentResult, target.toPath());
            toastNotifier.accept("Exported CSV to " + target.getName(), MainShellView.ToastType.SUCCESS);
        } catch (IOException ex) {
            UiAlerts.showError("CSV Export Failed", ex.getMessage());
        }
    }

    private void handleClear() {
        loadedRequests = Collections.emptyList();
        currentResult = null;
        loadedSnapshot = null;
        assignmentRows.clear();
        overflowItems.clear();
        updateKpis(0, 0, 0, 0, null);
        sourceStatusLabel.setText("Cleared simulation view.");
        renderEmptyGantt();
    }

    private void updateKpis(int requestCount,
                            int inventoryCount,
                            int minRooms,
                            int deficit,
                            LocalTime peakTime) {
        requestsKpi.setText(String.valueOf(requestCount));
        inventoryKpi.setText(String.valueOf(inventoryCount));
        minRoomsKpi.setText(String.valueOf(minRooms));
        deficitKpi.setText(String.valueOf(deficit));
        deficitKpi.getStyleClass().removeAll("kpi-value", "kpi-value-danger", "kpi-value-ok");
        if (deficit > 0) {
            deficitKpi.getStyleClass().add("kpi-value-danger");
        } else if (requestCount > 0) {
            deficitKpi.getStyleClass().add("kpi-value-ok");
        } else {
            deficitKpi.getStyleClass().add("kpi-value");
        }
        peakTimeKpi.setText(peakTime != null ? peakTime.toString() : "--");
        saveSnapBtn.setDisable(currentResult == null && loadedSnapshot == null);
        exportCsvBtn.setDisable(currentResult == null);
    }

    private void renderEmptyGantt() {
        ganttCanvas.setWidth(820);
        ganttCanvas.setHeight(220);
        GraphicsContext gc = ganttCanvas.getGraphicsContext2D();
        gc.setFill(Color.WHITE);
        gc.fillRect(0, 0, ganttCanvas.getWidth(), ganttCanvas.getHeight());
        gc.setFill(Color.web("#64748b"));
        gc.setFont(Font.font("System", 13));
        gc.fillText("Run partitioning or load a .dws snapshot to render the room-track Gantt timeline.", 24, 48);
    }

    private void renderGanttTimeline(Map<String, List<BookingRequest>> tracks, int inventoryCount) {
        if (tracks.isEmpty()) {
            renderEmptyGantt();
            return;
        }

        LocalTime rangeStart = context.getConfig().getOfficeOpen();
        LocalTime rangeEnd = context.getConfig().getOfficeClose();
        for (List<BookingRequest> list : tracks.values()) {
            for (BookingRequest req : list) {
                if (req.getSlot().getStartTime().isBefore(rangeStart)) {
                    rangeStart = LocalTime.of(req.getSlot().getStartTime().getHour(), 0);
                }
                if (req.getSlot().getEndTime().isAfter(rangeEnd)) {
                    LocalTime end = req.getSlot().getEndTime();
                    rangeEnd = end.getMinute() == 0
                            ? end
                            : (end.getHour() >= 23 ? LocalTime.of(23, 59) : LocalTime.of(end.getHour() + 1, 0));
                }
            }
        }

        long totalMinutes = Math.max(60, Duration.between(rangeStart, rangeEnd).toMinutes());
        int totalHours = (int) Math.ceil(totalMinutes / 60.0);

        double labelWidth = 185;
        double rightPad = 24;
        double topPad = 36;
        double rowHeight = 34;
        double rowGap = 8;
        double chartWidth = Math.max(640, totalHours * 64.0);
        double width = labelWidth + chartWidth + rightPad;
        double height = Math.max(220, topPad + tracks.size() * (rowHeight + rowGap) + 20);

        ganttCanvas.setWidth(width);
        ganttCanvas.setHeight(height);

        GraphicsContext gc = ganttCanvas.getGraphicsContext2D();
        gc.setFill(Color.WHITE);
        gc.fillRect(0, 0, width, height);

        // Hour grid lines and labels
        gc.setFont(Font.font("System", FontWeight.BOLD, 11));
        for (int h = 0; h <= totalHours; h++) {
            double x = labelWidth + (h * 60.0 / totalMinutes) * chartWidth;
            gc.setStroke(Color.web("#e2e8f0"));
            gc.setLineWidth(1);
            gc.strokeLine(x, topPad - 8, x, height - 10);

            LocalTime tick = rangeStart.plusHours(h);
            gc.setFill(Color.web("#64748b"));
            gc.fillText(String.format("%02d:00", tick.getHour()), x - 14, 22);
        }

        int rowIdx = 0;
        for (Map.Entry<String, List<BookingRequest>> entry : tracks.entrySet()) {
            double y = topPad + rowIdx * (rowHeight + rowGap);
            String label = entry.getKey();
            boolean isOverflow = label.startsWith("Overflow Track") || (rowIdx + 1) > inventoryCount;

            gc.setFill(isOverflow ? Color.web("#fef2f2") : (rowIdx % 2 == 0 ? Color.web("#f8fafc") : Color.WHITE));
            gc.fillRect(0, y, width - rightPad, rowHeight);

            gc.setFill(isOverflow ? Color.web("#991b1b") : Color.web("#1e293b"));
            gc.setFont(Font.font("System", FontWeight.SEMI_BOLD, 12));
            String trimmedLabel = label.length() > 24 ? label.substring(0, 21) + "..." : label;
            gc.fillText(trimmedLabel, 12, y + 21);

            Color barColor = isOverflow ? OVERFLOW_COLOR : HONORED_PALETTE[rowIdx % HONORED_PALETTE.length];
            for (BookingRequest req : entry.getValue()) {
                long startMins = Duration.between(rangeStart, req.getSlot().getStartTime()).toMinutes();
                long durMins = req.getSlot().durationMinutes();
                double x = labelWidth + (startMins / (double) totalMinutes) * chartWidth;
                double barW = Math.max(8, (durMins / (double) totalMinutes) * chartWidth - 2);

                gc.setFill(barColor);
                gc.fillRoundRect(x + 1, y + 4, barW, rowHeight - 8, 6, 6);

                if (barW >= 46) {
                    gc.setFill(Color.WHITE);
                    gc.setFont(Font.font("System", FontWeight.BOLD, 10));
                    gc.fillText(req.getRequestId(), x + 6, y + 21);
                }
            }
            rowIdx++;
        }
    }

    private Integer parseSelectedFloor() {
        String value = floorBox.getValue();
        if (value == null || "All Floors".equals(value)) {
            return null;
        }
        return Integer.parseInt(value.replace("Floor ", "").trim());
    }

    private static AssignmentRow toAssignmentRow(String space, BookingRequest req, String status) {
        return new AssignmentRow(
                space,
                req.getRequestId(),
                req.getRequesterName(),
                req.getSlot().getStartTime() + " - " + req.getSlot().getEndTime(),
                req.getAttendeeCount(),
                status,
                req.getNotes());
    }

    private static String formatOverflowLine(BookingRequest req) {
        return req.getRequestId() + "  •  " + req.getRequesterName()
                + "  (" + req.getSlot().getStartTime() + "-" + req.getSlot().getEndTime()
                + ", " + req.getAttendeeCount() + " ppl)";
    }

    private static Label sectionLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("section-title");
        return label;
    }
}
