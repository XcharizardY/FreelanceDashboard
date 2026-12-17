# Freelance OS — Dashboard Edition

A desktop app for freelancers to manage clients, projects, time tracking, and invoicing — built with JavaFX and a local SQLite database.

## Features

- **Dashboard** — monthly revenue, active projects, hours tracked, and a revenue trend chart
- **Clients** — add, edit, and delete client records
- **Projects** — track project status, assign clients, and set estimated hours with tracked-vs-estimated progress
- **Time Tracker** — start/stop timer per project, logs entries with task descriptions
- **Invoices** — generate invoices from unbilled tracked hours, mark as paid, and print (or save as PDF via your OS print dialog)
- **Platform income** — import Upwork/Fiverr earnings CSV exports, review them, and add confirmed net earnings to dashboard revenue without creating fake local invoices
- **Time Inbox** — review optional local window-activity suggestions before approving them into billable time
- **Project status reports** — copy a current Markdown update for a selected project directly to the clipboard
- **Pipeline projection** — see the estimated unbilled value of active projects on the dashboard

## Tech Stack

- **Java 25**
- **JavaFX 17.0.6** (`javafx-controls`, `javafx-fxml`)
- **[AtlantaFX](https://github.com/mkpaz/atlantafx) 2.0.1** — PrimerDark base with the app's dark brand theme
- **SQLite** (via `sqlite-jdbc` 3.42.0.0) — local, file-based database, no server required
- **Maven** — build and dependency management

## Prerequisites

- JDK 25 or later
- Maven 3.6+

## Running the App

```bash
mvn javafx:run
```

This launches the app via `com.said.freelance.Launcher`. On first run, it creates a local SQLite database in your per-user data folder (`%LOCALAPPDATA%\FreelanceDashboard\freelance.db` on Windows; `~/.freelance-dashboard/freelance.db` elsewhere) and initializes the schema automatically — no manual setup required. If an older `data/freelance.db` exists in the directory you launch from, it is copied to the new location on first launch and the original is removed after the copy succeeds. If both files already exist, the per-user database wins, the legacy file is left untouched, and a warning dialog appears after the main window opens (the same warning is also written to stderr) so the old file is not silently ignored.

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
├── config/                    # Local settings + IMAP receipt configuration
├── dao/                       # SQLite access (connection, invoices, suggestions, documents)
├── model/                     # Client, Project, Invoice, TimeEntry, PaymentEvent, ...
├── service/                   # Pollers, payment reconciliation, reports, system tray
├── ui/                        # One controller per screen
└── util/
    ├── Money.java             # Locale-independent money parsing/formatting
    └── UIUtils.java           # Shared dialog/alert/dropdown helpers

src/main/resources/
├── fxml/                      # One FXML view per screen
├── css/app.css                # App-wide dark brand styling
├── schema.sql                 # Database schema, run on every startup (idempotent)
└── logo.png                   # App icon / branding
```

## Data

Your data lives in a local SQLite file under `%LOCALAPPDATA%\FreelanceDashboard\` (or `~/.freelance-dashboard/` outside Windows), not in the repository or OneDrive. The app does not upload your clients, projects, time entries, or invoices anywhere. The one optional exception is the IMAP receipt poller, which reads payment emails from the mailbox you configure; it never sends data to a third party.

Because the database path is fixed per user, starting the app from a different folder no longer creates a second empty database. Set the `freelance.db.path` JVM system property (for example when launching the built jar directly) to use a portable/test location instead. The legacy `data/freelance.db` location is only used for the one-time migration described above.

A fresh database starts empty: no sample clients, projects, time entries, invoices, or payments are created. To load the demonstration data set on a genuinely empty database, set `FREELANCE_DB_SEED_SAMPLE_DATA=true` before `mvn javafx:run` (the environment variable reaches the forked app JVM), or pass `-Dfreelance.db.seedSampleData=true` when launching the built jar. Seeding is recorded in `app_meta`, so deleting the samples — or all clients later — never brings them back. If an older database still contains `INV-SAMPLE-001`, it is left untouched; delete that invoice manually if you no longer want the sample in your revenue.

Run the financial regression tests with:

```bash
mvn test
```

## Payment QA

The localhost-only sandbox is opt-in and binds to `127.0.0.1` only. It also requires an explicit secret; there is no default:

```bash
PAYMENT_QA_SECRET=choose-a-long-random-value mvn javafx:run -Pqa-sandbox
```

The `PAYMENT_QA_SECRET` environment variable is the simplest option because the JavaFX Maven plugin forks the app JVM. If you launch the built jar directly, `-Dpayment.qa.secret=...` also works (with `PAYMENT_QA_SANDBOX=true` to enable the sandbox). If the sandbox is enabled without a secret, it logs a message and stays off. See the [Payment Webhook QA Portfolio Report](docs/payment-qa-portfolio-report.md) for the sandbox architecture and reconciliation scenarios. The production receipt path is the IMAP poller configured in `config/payment-email.properties`; the sandbox is never used for real payments.

The IMAP poller matches sender addresses exactly, ignoring display names, and refuses to run with an empty `sender.filter`. It also requires the receiving mail provider's `Authentication-Results` header to report SPF and DKIM pass and rejects an explicit DMARC failure. That check is on by default; set `auth.require.pass=false` only if your mail server does not add the header. Optionally set `auth.authserv.id` (for example `mx.google.com`) so a sender-forged header is not trusted. The poller trusts the provider's verdict rather than verifying signatures itself. Full receipt bodies are not stored by default; set `store.raw.receipt=true` only when debugging, and the stored copy is capped at 2 KB.

A receipt is recorded only when the subject or current message contains an explicit confirmation such as "amount paid", "payment received", "you received", or "paid in full". A bare total, an invoice-sent notice, or a status update is not enough. Receipts are also rejected when the subject or body says a payment failed, was declined, refunded, disputed, is still pending or scheduled, is on hold or under review, or is only a reminder. Common footer/link wording such as "Refund policy" and "Processing fee" is excluded from those checks. Emails that name more than one conflicting invoice number are skipped rather than guessed. HTML-only receipts are converted to text, and a plain-text sibling is preferred when both versions exist. Amounts are read in `$`/`USD`, `€`/`EUR`, `£`/`GBP`, `CA$`/`CAD`, and `A$`/`AUD`, including both `550.00` and `550,00` decimal styles; a bare number with no currency marker is never treated as money. Local invoices are USD-denominated, so a receipt in another currency is stored as an unmatched event and never marks a USD invoice paid. Known limits: a real receipt whose only negative-looking wording is a footer such as "Pending balance" or "payout is scheduled" is skipped too; mark that invoice paid manually.

## Platform income (Upwork/Fiverr)

Marketplace payouts are stored in a separate `platform_income` ledger. They are **not** written to `invoices` or `payment_events`, because the platform invoices the client itself and there is no matching local invoice. Dashboard monthly revenue and the trend chart combine direct invoice payments with confirmed platform net earnings.

1. Export your earnings/transaction history from Upwork or Fiverr as CSV.
2. Open **Platforms** in the sidebar, pick the platform, then click **Choose CSV**.
3. The export is parsed and staged for review. Completed, positive, USD earnings are ticked by default. Fees, withdrawals, refunds, pending-clearance rows, and non-USD rows are staged but left unchecked.
4. Optionally match selected rows to a local client/project (CSV client names also auto-match case-insensitively when the match is unique).
5. Click **Import selected** to add the rows to revenue, or **Ignore selected** to keep them out of revenue. The **Show** dropdown switches between pending, imported, and ignored rows so you can audit what was recorded. In the Ignored view, select rows and click **Restore to pending** to undo an accidental ignore.

Import rules:

- Only net earnings count toward revenue. An explicit net column wins; otherwise the amount minus an explicit fee column is used; a single amount column is treated as net.
- Fees are shown on the review row and are never subtracted from revenue a second time. Withdrawals and refunds are recorded for audit but do not count as income.
- Every row keeps its own currency. Dashboard headline totals and the trend chart are USD-only in this version, so non-USD rows are stored and reviewed but excluded from those USD figures. The ledger queries (`RevenueDao`) already return per-currency totals for a future currency-aware display.
- Platform income is separate from local invoices. If a marketplace job is recorded here, do not also create a local invoice for the same payment or it will be counted twice.
- Re-importing the same file is safe: `(platform, external_id)` is unique, so staged/imported/ignored rows are never duplicated or resurrected. A pending row is refreshed when a later export shows it completed, so pending clearance can become importable. Exports without transaction/order IDs fall back to a stable content hash; the second and later identical rows in one file get an occurrence suffix so they stay separate entries instead of collapsing into one.
- Status matching is negation-aware: `Unpaid`, `Incomplete`, `Not delivered`, `Partially paid`, and `In progress` are not treated as completed, and cancellation/refund text in the type or description is classified as a refund even when the export has no status column. Upwork's `Ref ID` header is recognized as a transaction id.
- This phase is CSV-only. There is no live Upwork/Fiverr API, OAuth, credential storage, or scraping. A future Upwork connector can use its GraphQL transaction history; Fiverr has no public seller earnings API.
- Real Upwork/Fiverr export headers have not been verified against live files. If a real export reports an unreadable date or amount column, the detected header row is shown so the alias list can be extended.

The CSV reader is built in (RFC 4180 quoted fields, embedded commas/newlines, UTF-8 BOM, comma or semicolon delimiter) so the offline Maven build has no extra dependencies. Common header variants are recognized automatically; if the date or amount column cannot be found, the app reports the headers it detected instead of guessing.

Run the platform-import tests with the rest of the suite:

```bash
mvn test
```

## Time Inbox Setup

The Time Inbox is deliberately approval-based: its optional Python tracker creates local `time_suggestions` only. Nothing reaches `time_entries` until you select a suggestion in the app and click **Approve to Ledger**.

1. Copy [time-tracker-rules.json.example](config/time-tracker-rules.json.example) to `config/time-tracker-rules.json` and map each window-title fragment to one of your project names. Leave `database` blank to use the same per-user database as the app; the old `../data/freelance.db` value is recognized and redirected. Stored `source_window` values are truncated to 200 characters.
2. Install the tracker dependency: `py -m pip install -r tools/requirements-time-inbox.txt`.
3. Start it with `py tools/time_inbox_tracker.py`, then review suggestions in **Time Tracker > Approval Inbox**.

The dashboard's pipeline and the copied status reports use `hourly.rate` from `config/freelance.properties`. Copy [freelance.properties.example](config/freelance.properties.example) to that path and set your rate; the visible fallback is $100/hr.

## Billing integrity rules

- Invoice numbers come from a persistent per-year sequence and are **never reused**, even if the latest invoice is deleted. Payment events also store the invoice's database id, so an old payment cannot be credited to a later invoice that happens to share a number.
- Creating an invoice shows every unbilled time entry for the client. **Only the entries you tick are attached** to that invoice; the rest stay unbilled. If a selected entry was billed or moved to another client while the dialog was open, the whole invoice is rolled back instead of saving an amount that no longer matches its hours.
- A paid invoice cannot be deleted, and neither can any invoice with a recorded (including partial) payment. Draft/Sent invoices with no payments can be deleted and their attached hours return to the unbilled pool.
- **Mark Paid** asks for confirmation and writes a `MANUAL` row to `payment_events`, so a later matching receipt is rejected as an overpayment instead of double-counting the invoice.
- Amounts accept both `500.50` and `500,50`, display consistently as `$1,234.56`, and are rounded to whole cents. `0,500` is read as `0.5` rather than `500`, and amounts above `100,000,000` are rejected as likely typos.

## License

MIT — see [LICENSE](LICENSE).
