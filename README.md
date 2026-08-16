# Freelance OS — Dashboard Edition

A desktop app for freelancers to manage clients, projects, time tracking, and invoicing — built with JavaFX and a local SQLite database.

## Features

- **Dashboard** — monthly revenue, active projects, hours tracked, and a revenue trend chart
- **Clients** — add, edit, and delete client records
- **Projects** — track project status, assign clients, and set estimated hours with tracked-vs-estimated progress
- **Time Tracker** — start/stop timer per project, logs entries with task descriptions
- **Invoices** — generate invoices from unbilled tracked hours, mark as paid, and print (or save as PDF via your OS print dialog)

## Tech Stack

- **Java 21**
- **JavaFX 17.0.6** (`javafx-controls`, `javafx-fxml`)
- **[AtlantaFX](https://github.com/mkpaz/atlantafx) 2.0.1** — PrimerDark/PrimerLight theming
- **SQLite** (via `sqlite-jdbc` 3.42.0.0) — local, file-based database, no server required
- **Maven** — build and dependency management

## Prerequisites

- JDK 21 or later
- Maven 3.6+

## Running the App

```bash
mvn javafx:run
```

This launches the app via `com.said.freelance.Launcher`. On first run, it creates a local SQLite database at `data/freelance.db` and initializes the schema automatically — no manual setup required.

If you ever hit a stale-build error (a class not found immediately after a successful compile), clear the build cache and try again:

```bash
mvn clean javafx:run
```

## Building

```bash
mvn compile
```

Compiled classes and resources land in `target/`.

## Project Structure

```
src/main/java/com/said/freelance/
├── Main.java                  # Application entry point
├── Launcher.java              # Delegates to Main (works around a javafx-maven-plugin quirk)
├── dao/
│   └── DatabaseConnection.java  # SQLite connection + schema initialization
├── model/                     # Client, Project, Invoice, TimeEntry
├── ui/                        # One controller per screen
└── util/
    └── UIUtils.java           # Shared dialog/alert/dropdown helpers

src/main/resources/
├── fxml/                      # One FXML view per screen
├── css/app.css                # App-wide styling (brand accent, dark/light theme support)
├── schema.sql                 # Database schema, run on every startup (idempotent)
└── logo.png                   # App icon / branding
```

## Data

Your data lives in `data/freelance.db`, a local SQLite file — nothing leaves your machine. This path is excluded from version control (see `.gitignore`), so each developer's local data stays separate from the repository.

## License

MIT — see [LICENSE](LICENSE).
