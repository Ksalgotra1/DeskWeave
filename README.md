# DeskWeave - Smart Workspace Booking & Capacity Planning Platform

**DeskWeave** is a modular Java 21 + OpenJFX 21 + PostgreSQL 16 desktop platform for reserving desks and meeting rooms while giving facilities teams capacity intelligence instead of a plain scheduling grid.

## Key Capabilities

- **Employee Workspace Booking & Check-In**:
  - Search and filter active Desks & Meeting Rooms by type, floor, minimum capacity, and amenities (`Monitor`, `Standing`, `Projector`, `Whiteboard`).
  - Transactional booking creation with overlap protection, office-hours validation, and an in-memory FIFO `LinkedList` waitlist queue that promotes eligible entries on cancellation.
  - Check-in enforcement within the configurable grace window (`checkin.early.minutes` / `expiry.grace.minutes`) and role-aware cancellation with admin override.
- **Interval Partitioning Engine (`com.deskweave.engine`)**:
  - Pure Java $O(n \log n)$ min-heap (`PriorityQueue`) engine that computes `minRoomsNeeded`, binds intervals to physical inventory, identifies `peakConcurrencyTime`, and flags overflow demand.
  - Interactive **Partition Simulator** supporting live DB bookings, bulk CSV demand import (`sample-data/peak_day_requests.csv`), binary `.dws` snapshot save/load (`ObjectOutputStream` / `ObjectInputStream`), CSV result export, and a custom JavaFX `Canvas` Gantt room-track timeline.
- **Auto-Expiry & Hygiene (`BookingExpiryService`)**:
  - Background 30-second JavaFX `Timeline` sweeps overdue `CONFIRMED` bookings to `EXPIRED` and completed `CHECKED_IN` bookings to `COMPLETED` inside atomic JDBC transactions with `booking_audit_log` entries.
  - Includes a simulated clock offset and **"Run Expiry Sweep Now"** demo control in the Admin Capacity Planner.
- **Capacity Planning Module (`CapacityPlanningService`)**:
  - Mines 7 / 30 / 90 days of booking history across four pluggable `CapacityRule` strategies: `PeakShortageRule`, `UnderutilizedSpaceRule`, `NoShowWasteRule`, and `RoomSizeMismatchRule`.
  - Visualizes **Peak Hourly Demand vs Active Inventory** (`BarChart`) and **Booking Outcomes** (`PieChart`), and exports recommendations to CSV and printable HTML.

---

## Prerequisites

- **JDK 21+** (configured in `pom.xml` with `maven.compiler.release=21`)
- **Apache Maven 3.9+**
- **PostgreSQL 16** (local installation or Docker via `docker-compose.yml`)

> Automated unit and DAO tests run against **H2 in PostgreSQL compatibility mode**, so `mvn test` passes without a running PostgreSQL server.

---

## Quick Start

### 1. Start PostgreSQL 16 & Load Schema + Seed Data

Using Docker:

```bash
docker compose up -d
psql -h localhost -U deskweave -d deskweave -f sql/schema.sql
psql -h localhost -U deskweave -d deskweave -f sql/seed.sql
```

Or using a local PostgreSQL installation:

```bash
createdb deskweave
psql -d deskweave -f sql/schema.sql
psql -d deskweave -f sql/seed.sql
```

Connection settings and thresholds live in `config/deskweave.properties`.

### 2. Run Automated Tests

```bash
mvn clean test
```

### 3. Launch the JavaFX Desktop App

```bash
mvn javafx:run
```

---

## Demo Accounts (`sql/seed.sql`)

| Role | Email | Password |
| :--- | :--- | :--- |
| **Facilities Admin** | `admin@deskweave.io` | `admin123` |
| **Employee** | `alice@deskweave.io` | `pass123` |
| **Employee** | `bob@deskweave.io` | `pass123` |

*(Quick-fill buttons are also available on the Login screen.)*

---

## Package Structure

- `com.deskweave.app` - Application entry points (`Launcher`, `DeskWeaveApp`) and service wiring (`AppContext`)
- `com.deskweave.config` - External properties loader (`AppConfig`), `AppLogger`, and salted SHA-256 `PasswordHasher`
- `com.deskweave.model` - OOP domain hierarchy (`Bookable`, `Workspace`, `Desk`, `MeetingRoom`, `Booking`, `BookingRequest`, `CapacityRecommendation`, `CapacitySimulationSnapshot`)
- `com.deskweave.exception` - Custom exception hierarchy rooted at `DeskWeaveException`
- `com.deskweave.engine` - Min-heap `IntervalPartitioningEngine`, `RoomTrack`, and `PartitionResult`
- `com.deskweave.dao` - `DatabaseManager`, `GenericDao`, and PostgreSQL JDBC DAOs
- `com.deskweave.service` - `AuthService`, `WorkspaceService`, `BookingService`, `BookingExpiryService`, `CapacityPlanningService`, and `rules/*`
- `com.deskweave.io` - `CsvBookingIO`, `SnapshotSerializer` (`.dws`), `HtmlReportExporter`, and `ReportExporter`
- `com.deskweave.ui` - Pure JavaFX views (`MainShellView`, `LoginView`, `EmployeeBookingView`, `MyBookingsView`, `WorkspaceAdminView`, `PartitionSimulatorView`, `CapacityPlannerView`)

---

## 5-Minute Demo Walkthrough

1. **Employee Flow**: Sign in as **Alice**, filter Floor 2 Rooms, book an open slot, try an overlapping slot to trigger `BookingConflictException`, and click **Check In**.
2. **Admin Inventory**: Sign in as **Admin (Priya)**, open **Manage Workspaces**, and add/edit or toggle active status on a Desk or Meeting Room.
3. **Partition Simulator**: Open **Partition Simulator**, click **Import CSV** (`sample-data/peak_day_requests.csv`), inspect `minRoomsNeeded` vs physical inventory, overflow items, and the **Gantt Timeline**, then save and reload a `.dws` snapshot.
4. **Capacity Planner & Auto-Expiry**: Open **Capacity Planner** to review 30-day recommendations, inspect the `BarChart`/`PieChart`, export CSV or printable HTML, and use **Auto-Expiry & Demo Controls** to trigger an immediate expiry sweep.
