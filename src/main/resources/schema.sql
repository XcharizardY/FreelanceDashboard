CREATE TABLE IF NOT EXISTS clients (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    email TEXT,
    company TEXT
);

CREATE TABLE IF NOT EXISTS projects (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    client_id INTEGER,
    status TEXT DEFAULT 'Draft',
    description TEXT,
    estimated_hours REAL DEFAULT NULL,
    FOREIGN KEY(client_id) REFERENCES clients(id) ON DELETE SET NULL
);

CREATE TABLE IF NOT EXISTS invoices (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    invoice_number TEXT NOT NULL UNIQUE,
    client_id INTEGER NOT NULL,
    amount REAL NOT NULL,
    issue_date DATE NOT NULL,
    status TEXT DEFAULT 'Draft',
    FOREIGN KEY(client_id) REFERENCES clients(id) ON DELETE RESTRICT
);

CREATE TABLE IF NOT EXISTS time_entries (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    project_id INTEGER NOT NULL,
    task_description TEXT,
    duration_hours REAL NOT NULL,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    invoice_id INTEGER DEFAULT NULL,
    FOREIGN KEY(project_id) REFERENCES projects(id) ON DELETE CASCADE,
    FOREIGN KEY(invoice_id) REFERENCES invoices(id) ON DELETE SET NULL
);

-- Suggestions are deliberately separate from time_entries. A local tracker
-- may propose time based on window focus, but only an explicit approval in
-- the desktop app creates a billable ledger entry.
CREATE TABLE IF NOT EXISTS time_suggestions (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    project_id INTEGER,
    source_window TEXT NOT NULL,
    suggested_description TEXT,
    duration_hours REAL NOT NULL CHECK(duration_hours > 0),
    started_at DATETIME NOT NULL,
    ended_at DATETIME NOT NULL,
    status TEXT NOT NULL DEFAULT 'PENDING' CHECK(status IN ('PENDING', 'APPROVED', 'DISCARDED')),
    reviewed_at DATETIME,
    approved_time_entry_id INTEGER,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY(project_id) REFERENCES projects(id) ON DELETE SET NULL,
    FOREIGN KEY(approved_time_entry_id) REFERENCES time_entries(id) ON DELETE SET NULL
);

CREATE INDEX IF NOT EXISTS idx_time_suggestions_pending
    ON time_suggestions(status, ended_at DESC);

-- Immutable ledger of incoming payment signals, from either the IMAP
-- receipt poller (source='IMAP') or the localhost-only QA sandbox
-- (source='QA_SANDBOX'). message_id is the email Message-ID header for
-- IMAP events, whose UNIQUE constraint makes re-polling the same
-- mailbox window idempotent (a re-seen email is silently skipped rather
-- than double-processed). QA sandbox events pass a synthetic id instead.
CREATE TABLE IF NOT EXISTS payment_events (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    invoice_number TEXT NOT NULL,
    amount REAL,
    source TEXT NOT NULL, -- 'IMAP' or 'QA_SANDBOX'
    status TEXT DEFAULT 'MATCHED', -- 'MATCHED', 'PARTIAL', 'UNMATCHED', 'REJECTED'
    message_id TEXT UNIQUE,
    raw_receipt TEXT,
    processed_at DATETIME DEFAULT CURRENT_TIMESTAMP
);
