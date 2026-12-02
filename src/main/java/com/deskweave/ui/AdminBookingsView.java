package com.deskweave.ui;

import com.deskweave.app.AppContext;
import com.deskweave.exception.DataAccessException;
import com.deskweave.exception.DeskWeaveException;
import com.deskweave.model.Booking;
import com.deskweave.model.BookingStatus;
import com.deskweave.model.User;
import com.deskweave.model.Workspace;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * Facilities admin view listing all employees' bookings with explicit override-cancel and audit reason logging.
 */
public class AdminBookingsView extends VBox implements RefreshableView {

    private final AppContext context;
    private final User currentUser;
    private final BiConsumer<String, MainShellView.ToastType> toastNotifier;

    private final TextField searchField = new TextField();
    private final ComboBox<String> statusFilterBox = new ComboBox<>();
    private final Button overrideCancelBtn = new Button("Admin Override Cancel");

    private final ObservableList<Booking> tableRows = FXCollections.observableArrayList();
    private final TableView<Booking> bookingsTable = new TableView<>(tableRows);
    private final Label summaryLabel = new Label("0 bookings");

    private List<Booking> allBookings = Collections.emptyList();
    private Map<Integer, User> userIndex = Collections.emptyMap();
    private Map<Integer, Workspace> workspaceIndex = Collections.emptyMap();

    public AdminBookingsView(AppContext context,
                             User currentUser,
                             BiConsumer<String, MainShellView.ToastType> toastNotifier) {
        this.context = Objects.requireNonNull(context, "context must not be null");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser must not be null");
        this.toastNotifier = Objects.requireNonNull(toastNotifier, "toastNotifier must not be null");
        setSpacing(14);
        buildUi();
    }

    private void buildUi() {
        Label pageTitle = new Label("All Bookings (Admin Override)");
        pageTitle.getStyleClass().add("page-title");

        Label subtitle = new Label("Inspect all employee reservations across floors and override-cancel active slots with an audit reason.");
        subtitle.getStyleClass().add("muted-label");

        HBox toolbar = buildToolbar();
        buildTable();
        VBox.setVgrow(bookingsTable, Priority.ALWAYS);

        summaryLabel.getStyleClass().add("muted-label");
        getChildren().addAll(new VBox(2, pageTitle, subtitle), toolbar, bookingsTable, summaryLabel);
    }

    private HBox buildToolbar() {
        searchField.setPromptText("Search employee, workspace, or notes...");
        searchField.setPrefWidth(250);
        searchField.textProperty().addListener((obs, oldV, newV) -> applyFilters());

        statusFilterBox.getItems().addAll(
                "Active Only",
                "All Statuses",
                "CONFIRMED",
                "CHECKED_IN",
                "EXPIRED",
                "CANCELLED",
                "COMPLETED");
        statusFilterBox.setValue("Active Only");
        statusFilterBox.setOnAction(e -> applyFilters());

        Button refreshBtn = new Button("Refresh");
        refreshBtn.getStyleClass().add("secondary-btn");
        refreshBtn.setOnAction(e -> refreshData());

        overrideCancelBtn.getStyleClass().add("danger-btn");
        overrideCancelBtn.setDisable(true);
        overrideCancelBtn.setOnAction(e -> handleOverrideCancel());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox bar = new HBox(10,
                searchField,
                new Label("Status"), statusFilterBox,
                spacer,
                refreshBtn, overrideCancelBtn);
        bar.getStyleClass().add("card");
        bar.setPadding(new Insets(12, 16, 12, 16));
        bar.setAlignment(Pos.CENTER_LEFT);
        return bar;
    }

    private void buildTable() {
        TableColumn<Booking, Integer> idCol = new TableColumn<>("ID");
        idCol.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().getBookingId()));
        idCol.setPrefWidth(54);

        TableColumn<Booking, String> employeeCol = new TableColumn<>("Employee");
        employeeCol.setCellValueFactory(c -> {
            User u = userIndex.get(c.getValue().getUserId());
            return new ReadOnlyStringWrapper(u != null ? u.getFullName() : "User #" + c.getValue().getUserId());
        });
        employeeCol.setPrefWidth(175);

        TableColumn<Booking, String> wsCol = new TableColumn<>("Workspace");
        wsCol.setCellValueFactory(c -> {
            Workspace ws = workspaceIndex.get(c.getValue().getWorkspaceId());
            return new ReadOnlyStringWrapper(ws != null ? ws.getDisplayName() : "Workspace #" + c.getValue().getWorkspaceId());
        });
        wsCol.setPrefWidth(205);

        TableColumn<Booking, String> dateCol = new TableColumn<>("Date");
        dateCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().getSlot().getDate().toString()));
        dateCol.setPrefWidth(100);

        TableColumn<Booking, String> slotCol = new TableColumn<>("Time Slot");
        slotCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(
                c.getValue().getSlot().getStartTime() + " - " + c.getValue().getSlot().getEndTime()));
        slotCol.setPrefWidth(115);

        TableColumn<Booking, Integer> attCol = new TableColumn<>("Attendees");
        attCol.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().getAttendeeCount()));
        attCol.setPrefWidth(80);

        TableColumn<Booking, BookingStatus> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().getStatus()));
        statusCol.setPrefWidth(110);
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(BookingStatus status, boolean empty) {
                super.updateItem(status, empty);
                if (empty || status == null) {
                    setText(null);
                    setStyle("");
                    return;
                }
                setText(status.name());
                String color = switch (status) {
                    case CONFIRMED -> "#1d4ed8";
                    case CHECKED_IN, COMPLETED -> "#15803d";
                    case EXPIRED -> "#dc2626";
                    case CANCELLED -> "#64748b";
                };
                setStyle("-fx-font-weight: bold; -fx-text-fill: " + color + ";");
            }
        });

        TableColumn<Booking, String> notesCol = new TableColumn<>("Notes");
        notesCol.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().getNotes()));
        notesCol.setPrefWidth(200);

        bookingsTable.getColumns().setAll(List.of(
                idCol, employeeCol, wsCol, dateCol, slotCol, attCol, statusCol, notesCol));
        bookingsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        bookingsTable.setPlaceholder(new Label("No bookings match the current filter."));
        bookingsTable.getSelectionModel().selectedItemProperty().addListener((obs, oldB, newB) ->
                overrideCancelBtn.setDisable(newB == null || !newB.getStatus().isActiveSlot()));
    }

    @Override
    public void refreshData() {
        try {
            Map<Integer, User> usersMap = new HashMap<>();
            for (User u : context.getAuthService().listAllUsers()) {
                usersMap.put(u.getUserId(), u);
            }
            this.userIndex = usersMap;
            this.workspaceIndex = context.getWorkspaceService().indexById();
            this.allBookings = context.getBookingService().findAllBookings();
            applyFilters();
        } catch (DataAccessException ex) {
            toastNotifier.accept("Failed to load all bookings", MainShellView.ToastType.ERROR);
            UiAlerts.showError("Database Error", ex.getMessage());
        }
    }

    private void applyFilters() {
        String query = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);
        String statusMode = statusFilterBox.getValue();

        List<Booking> filtered = allBookings.stream()
                .filter(b -> matchesStatus(b.getStatus(), statusMode))
                .filter(b -> matchesQuery(b, query))
                .toList();

        tableRows.setAll(filtered);
        long activeCount = allBookings.stream().filter(b -> b.getStatus().isActiveSlot()).count();
        summaryLabel.setText("Showing " + filtered.size() + " of " + allBookings.size()
                + " booking(s)  •  " + activeCount + " active across all employees");
        Booking selected = bookingsTable.getSelectionModel().getSelectedItem();
        overrideCancelBtn.setDisable(selected == null || !selected.getStatus().isActiveSlot());
    }

    private static boolean matchesStatus(BookingStatus status, String mode) {
        if (mode == null || "All Statuses".equals(mode)) {
            return true;
        }
        if ("Active Only".equals(mode)) {
            return status.isActiveSlot();
        }
        return status.name().equals(mode);
    }

    private boolean matchesQuery(Booking booking, String query) {
        if (query.isEmpty()) {
            return true;
        }
        User emp = userIndex.get(booking.getUserId());
        Workspace ws = workspaceIndex.get(booking.getWorkspaceId());
        String empText = emp != null ? (emp.getFullName() + " " + emp.getEmail()).toLowerCase(Locale.ROOT) : "";
        String wsText = ws != null ? ws.getDisplayName().toLowerCase(Locale.ROOT) : "";
        String notesText = booking.getNotes().toLowerCase(Locale.ROOT);
        return empText.contains(query) || wsText.contains(query) || notesText.contains(query);
    }

    private void handleOverrideCancel() {
        Booking selected = bookingsTable.getSelectionModel().getSelectedItem();
        if (selected == null || !selected.getStatus().isActiveSlot()) {
            return;
        }

        User owner = userIndex.get(selected.getUserId());
        String ownerName = owner != null ? owner.getFullName() : "User #" + selected.getUserId();

        TextInputDialog reasonDialog = new TextInputDialog("Facilities override");
        UiAlerts.configureDialog(reasonDialog);
        reasonDialog.setTitle("Admin Override Cancel");
        reasonDialog.setHeaderText("Cancel booking #" + selected.getBookingId()
                + " for " + ownerName + " (" + selected.getSlot() + ")?");
        reasonDialog.setContentText("Audit reason (logged as ADMIN_CANCELLED):");

        Optional<String> reasonOpt = reasonDialog.showAndWait();
        if (reasonOpt.isEmpty()) {
            return;
        }

        try {
            Optional<Booking> promoted = context.getBookingService()
                    .cancelBooking(selected.getBookingId(), currentUser, reasonOpt.get());
            refreshData();
            if (promoted.isPresent()) {
                Booking next = promoted.get();
                UiAlerts.showInfo("Waitlist Promoted",
                        "Freed slot was automatically assigned to the next waitlisted employee (Booking #"
                                + next.getBookingId() + ").");
                toastNotifier.accept(
                        "Override cancelled #" + selected.getBookingId() + " & promoted #" + next.getBookingId(),
                        MainShellView.ToastType.INFO);
            } else {
                toastNotifier.accept(
                        "Admin override cancelled booking #" + selected.getBookingId(),
                        MainShellView.ToastType.INFO);
            }
        } catch (DeskWeaveException ex) {
            UiAlerts.showWarning("Override Cancel Failed", ex.getMessage());
        } catch (DataAccessException ex) {
            UiAlerts.showError("Database Error", ex.getMessage());
        }
    }
}
