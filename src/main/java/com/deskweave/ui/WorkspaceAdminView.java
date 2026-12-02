package com.deskweave.ui;

import com.deskweave.app.AppContext;
import com.deskweave.exception.DataAccessException;
import com.deskweave.exception.DeskWeaveException;
import com.deskweave.model.Desk;
import com.deskweave.model.MeetingRoom;
import com.deskweave.model.Workspace;
import com.deskweave.model.WorkspaceType;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * Facilities admin CRUD view for managing {@link Desk} and {@link MeetingRoom} inventory.
 */
public class WorkspaceAdminView extends VBox implements RefreshableView {

    private final AppContext context;
    private final BiConsumer<String, MainShellView.ToastType> toastNotifier;

    private final TextField searchField = new TextField();
    private final ComboBox<String> typeFilterBox = new ComboBox<>();
    private final CheckBox activeOnlyCheck = new CheckBox("Active Only");

    private final Button editBtn = new Button("Edit Selected");
    private final Button toggleActiveBtn = new Button("Deactivate");

    private final ObservableList<Workspace> tableRows = FXCollections.observableArrayList();
    private final TableView<Workspace> workspaceTable = new TableView<>(tableRows);
    private final Label summaryLabel = new Label("0 workspaces");

    private List<Workspace> allWorkspaces = Collections.emptyList();

    public WorkspaceAdminView(AppContext context,
                              BiConsumer<String, MainShellView.ToastType> toastNotifier) {
        this.context = Objects.requireNonNull(context, "context must not be null");
        this.toastNotifier = Objects.requireNonNull(toastNotifier, "toastNotifier must not be null");
        setSpacing(14);
        buildUi();
    }

    private void buildUi() {
        Label pageTitle = new Label("Manage Workspaces");
        pageTitle.getStyleClass().add("page-title");

        Label subtitle = new Label("Add, edit, and activate or deactivate Desks and Meeting Rooms across floors.");
        subtitle.getStyleClass().add("muted-label");

        VBox headerBox = new VBox(2, pageTitle, subtitle);

        HBox toolbar = buildToolbar();
        buildTable();
        VBox.setVgrow(workspaceTable, Priority.ALWAYS);

        summaryLabel.getStyleClass().add("muted-label");

        getChildren().addAll(headerBox, toolbar, workspaceTable, summaryLabel);
    }

    private HBox buildToolbar() {
        searchField.setPromptText("Search code or name...");
        searchField.setPrefWidth(210);
        searchField.textProperty().addListener((obs, oldV, newV) -> applyFilters());

        typeFilterBox.getItems().addAll("All Types", "DESK", "ROOM");
        typeFilterBox.setValue("All Types");
        typeFilterBox.setOnAction(e -> applyFilters());

        activeOnlyCheck.setOnAction(e -> applyFilters());

        Button refreshBtn = new Button("Refresh");
        refreshBtn.getStyleClass().add("secondary-btn");
        refreshBtn.setOnAction(e -> refreshData());

        Button addBtn = new Button("+ Add Workspace");
        addBtn.getStyleClass().add("primary-btn");
        addBtn.setOnAction(e -> openWorkspaceDialog(null));

        editBtn.getStyleClass().add("secondary-btn");
        editBtn.setDisable(true);
        editBtn.setOnAction(e -> {
            Workspace selected = workspaceTable.getSelectionModel().getSelectedItem();
            if (selected != null) {
                openWorkspaceDialog(selected);
            }
        });

        toggleActiveBtn.getStyleClass().add("danger-btn");
        toggleActiveBtn.setDisable(true);
        toggleActiveBtn.setOnAction(e -> handleToggleActive());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox bar = new HBox(10,
                searchField, typeFilterBox, activeOnlyCheck,
                spacer,
                refreshBtn, addBtn, editBtn, toggleActiveBtn);
        bar.getStyleClass().add("card");
        bar.setPadding(new Insets(12, 16, 12, 16));
        bar.setAlignment(Pos.CENTER_LEFT);
        return bar;
    }

    private void buildTable() {
        TableColumn<Workspace, String> codeCol = new TableColumn<>("Code");
        codeCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().getCode()));
        codeCol.setPrefWidth(95);

        TableColumn<Workspace, String> nameCol = new TableColumn<>("Name");
        nameCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().getName()));
        nameCol.setPrefWidth(210);

        TableColumn<Workspace, String> typeCol = new TableColumn<>("Type");
        typeCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().getWorkspaceType().name()));
        typeCol.setPrefWidth(90);

        TableColumn<Workspace, Integer> floorCol = new TableColumn<>("Floor");
        floorCol.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().getFloor()));
        floorCol.setPrefWidth(75);

        TableColumn<Workspace, Integer> capCol = new TableColumn<>("Capacity");
        capCol.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().getCapacity()));
        capCol.setPrefWidth(85);

        TableColumn<Workspace, String> amenitiesCol = new TableColumn<>("Amenities");
        amenitiesCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().getAmenitySummary()));
        amenitiesCol.setPrefWidth(210);

        TableColumn<Workspace, Boolean> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().isActive()));
        statusCol.setPrefWidth(110);
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Boolean active, boolean empty) {
                super.updateItem(active, empty);
                if (empty || active == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                Label badge = new Label(active ? "ACTIVE" : "INACTIVE");
                badge.getStyleClass().add(active ? "status-active" : "status-inactive");
                setGraphic(badge);
                setText(null);
            }
        });

        workspaceTable.getColumns().setAll(List.of(
                codeCol, nameCol, typeCol, floorCol, capCol, amenitiesCol, statusCol));
        workspaceTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        workspaceTable.setPlaceholder(new Label("No workspaces match the current filters."));
        workspaceTable.getSelectionModel().selectedItemProperty().addListener((obs, oldWs, newWs) ->
                updateSelectionButtons(newWs));
    }

    @Override
    public void refreshData() {
        try {
            allWorkspaces = context.getWorkspaceService().listAll();
            applyFilters();
        } catch (DataAccessException ex) {
            toastNotifier.accept("Failed to load workspaces", MainShellView.ToastType.ERROR);
            UiAlerts.showError("Database Error", ex.getMessage());
        }
    }

    private void applyFilters() {
        String query = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);
        String selectedType = typeFilterBox.getValue();
        boolean activeOnly = activeOnlyCheck.isSelected();

        List<Workspace> filtered = allWorkspaces.stream()
                .filter(ws -> !activeOnly || ws.isActive())
                .filter(ws -> "All Types".equals(selectedType)
                        || ws.getWorkspaceType().name().equals(selectedType))
                .filter(ws -> query.isEmpty()
                        || ws.getCode().toLowerCase(Locale.ROOT).contains(query)
                        || ws.getName().toLowerCase(Locale.ROOT).contains(query))
                .toList();

        tableRows.setAll(filtered);
        long activeCount = filtered.stream().filter(Workspace::isActive).count();
        summaryLabel.setText("Showing " + filtered.size() + " of " + allWorkspaces.size()
                + " workspace(s)  •  " + activeCount + " active");
        updateSelectionButtons(workspaceTable.getSelectionModel().getSelectedItem());
    }

    private void updateSelectionButtons(Workspace selected) {
        if (selected == null) {
            editBtn.setDisable(true);
            toggleActiveBtn.setDisable(true);
            toggleActiveBtn.setText("Deactivate");
            return;
        }
        editBtn.setDisable(false);
        toggleActiveBtn.setDisable(false);
        toggleActiveBtn.getStyleClass().removeAll("danger-btn", "success-btn");
        if (selected.isActive()) {
            toggleActiveBtn.setText("Deactivate");
            toggleActiveBtn.getStyleClass().add("danger-btn");
        } else {
            toggleActiveBtn.setText("Activate");
            toggleActiveBtn.getStyleClass().add("success-btn");
        }
    }

    private void openWorkspaceDialog(Workspace existing) {
        boolean isEdit = existing != null;

        Dialog<Workspace> dialog = new Dialog<>();
        UiAlerts.configureDialog(dialog);
        dialog.setTitle(isEdit ? "Edit Workspace: " + existing.getCode() : "Add New Workspace");
        dialog.setHeaderText(isEdit ? "Update workspace details" : "Create a new Desk or Meeting Room");

        ButtonType saveBtnType = new ButtonType(isEdit ? "Save Changes" : "Create Workspace",
                ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBtnType, ButtonType.CANCEL);

        TextField codeField = new TextField(isEdit ? existing.getCode() : "");
        codeField.setPromptText("e.g., D-105 or R-204");

        TextField nameField = new TextField(isEdit ? existing.getName() : "");
        nameField.setPromptText("e.g., Focus Pod Delta");

        ComboBox<WorkspaceType> typeBox = new ComboBox<>();
        typeBox.getItems().addAll(WorkspaceType.DESK, WorkspaceType.ROOM);
        typeBox.setValue(isEdit ? existing.getWorkspaceType() : WorkspaceType.ROOM);
        typeBox.setDisable(isEdit);

        TextField floorField = new TextField(isEdit ? String.valueOf(existing.getFloor()) : "1");
        TextField capacityField = new TextField(isEdit ? String.valueOf(existing.getCapacity()) : "4");
        CheckBox activeCheck = new CheckBox("Workspace is active");
        activeCheck.setSelected(!isEdit || existing.isActive());

        CheckBox monitorCheck = new CheckBox("Has Monitor");
        CheckBox standingCheck = new CheckBox("Standing Desk");
        CheckBox projectorCheck = new CheckBox("Has Projector");
        CheckBox whiteboardCheck = new CheckBox("Has Whiteboard");

        if (existing instanceof Desk desk) {
            monitorCheck.setSelected(desk.isHasMonitor());
            standingCheck.setSelected(desk.isStandingDesk());
        } else if (existing instanceof MeetingRoom room) {
            projectorCheck.setSelected(room.isHasProjector());
            whiteboardCheck.setSelected(room.isHasWhiteboard());
        }

        HBox deskAmenities = new HBox(14, monitorCheck, standingCheck);
        HBox roomAmenities = new HBox(14, projectorCheck, whiteboardCheck);

        Runnable syncAmenityVisibility = () -> {
            boolean isDesk = typeBox.getValue() == WorkspaceType.DESK;
            deskAmenities.setVisible(isDesk);
            deskAmenities.setManaged(isDesk);
            roomAmenities.setVisible(!isDesk);
            roomAmenities.setManaged(!isDesk);
            if (!isEdit && isDesk && "4".equals(capacityField.getText().trim())) {
                capacityField.setText("1");
            }
        };
        typeBox.setOnAction(e -> syncAmenityVisibility.run());
        syncAmenityVisibility.run();

        Label errorLabel = new Label();
        errorLabel.getStyleClass().add("error-label");
        errorLabel.setWrapText(true);
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);

        ColumnConstraints labelCol = new ColumnConstraints();
        labelCol.setMinWidth(78);
        labelCol.setPrefWidth(86);
        labelCol.setHgrow(Priority.NEVER);
        ColumnConstraints inputCol = new ColumnConstraints();
        inputCol.setHgrow(Priority.ALWAYS);
        inputCol.setFillWidth(true);

        GridPane grid = new GridPane();
        grid.getColumnConstraints().addAll(labelCol, inputCol);
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(12));

        grid.add(new Label("Code"), 0, 0);
        grid.add(codeField, 1, 0);
        grid.add(new Label("Name"), 0, 1);
        grid.add(nameField, 1, 1);
        grid.add(new Label("Type"), 0, 2);
        grid.add(typeBox, 1, 2);
        grid.add(new Label("Floor"), 0, 3);
        grid.add(floorField, 1, 3);
        grid.add(new Label("Capacity"), 0, 4);
        grid.add(capacityField, 1, 4);
        grid.add(new Label("Amenities"), 0, 5);
        grid.add(new VBox(4, deskAmenities, roomAmenities), 1, 5);
        grid.add(activeCheck, 1, 6);
        grid.add(errorLabel, 0, 7, 2, 1);

        GridPane.setHgrow(codeField, Priority.ALWAYS);
        GridPane.setHgrow(nameField, Priority.ALWAYS);

        dialog.getDialogPane().setContent(grid);

        final Workspace[] parsedHolder = new Workspace[1];
        Button okButton = (Button) dialog.getDialogPane().lookupButton(saveBtnType);
        okButton.addEventFilter(ActionEvent.ACTION, event -> {
            try {
                String code = codeField.getText() == null ? "" : codeField.getText().trim();
                String name = nameField.getText() == null ? "" : nameField.getText().trim();
                int floor = Integer.parseInt(floorField.getText().trim());
                int capacity = Integer.parseInt(capacityField.getText().trim());
                int id = isEdit ? existing.getId() : 0;

                if (typeBox.getValue() == WorkspaceType.DESK) {
                    parsedHolder[0] = new Desk(
                            id, code, name, floor, capacity, activeCheck.isSelected(),
                            monitorCheck.isSelected(), standingCheck.isSelected());
                } else {
                    parsedHolder[0] = new MeetingRoom(
                            id, code, name, floor, capacity, activeCheck.isSelected(),
                            projectorCheck.isSelected(), whiteboardCheck.isSelected());
                }
            } catch (NumberFormatException ex) {
                showInlineError(errorLabel, "Floor and Capacity must be valid whole numbers.");
                event.consume();
            } catch (IllegalArgumentException ex) {
                showInlineError(errorLabel, ex.getMessage());
                event.consume();
            }
        });

        dialog.setResultConverter(btn -> btn == saveBtnType ? parsedHolder[0] : null);
        Optional<Workspace> result = dialog.showAndWait();
        if (result.isEmpty()) {
            return;
        }

        Workspace payload = result.get();
        try {
            if (isEdit) {
                Workspace updated = context.getWorkspaceService().updateWorkspace(payload);
                toastNotifier.accept("Updated workspace " + updated.getCode(), MainShellView.ToastType.SUCCESS);
            } else {
                Workspace created = context.getWorkspaceService().createWorkspace(payload);
                toastNotifier.accept("Created workspace " + created.getCode(), MainShellView.ToastType.SUCCESS);
            }
            refreshData();
        } catch (DeskWeaveException ex) {
            UiAlerts.showError("Workspace Save Failed", ex.getMessage());
        }
    }

    private void handleToggleActive() {
        Workspace selected = workspaceTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        boolean targetActive = !selected.isActive();
        String verb = targetActive ? "Activate" : "Deactivate";
        boolean confirmed = UiAlerts.confirm(
                verb + " Workspace",
                verb + " " + selected.getDisplayName() + "?",
                targetActive
                        ? "This workspace will become available for employee reservations and capacity analysis."
                        : "Inactive workspaces will be hidden from employee search and excluded from active inventory.");
        if (!confirmed) {
            return;
        }

        try {
            Workspace updated = context.getWorkspaceService().setWorkspaceActive(selected.getId(), targetActive);
            toastNotifier.accept(
                    (updated.isActive() ? "Activated " : "Deactivated ") + updated.getCode(),
                    MainShellView.ToastType.INFO);
            refreshData();
        } catch (DeskWeaveException ex) {
            UiAlerts.showError("Status Update Failed", ex.getMessage());
        }
    }

    private static void showInlineError(Label errorLabel, String message) {
        errorLabel.setText(message);
        errorLabel.setVisible(true);
        errorLabel.setManaged(true);
    }
}
