-- 1. Master Record: Clients
CREATE TABLE IF NOT EXISTS clients (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    email TEXT,
    company TEXT,
    hourly_rate REAL DEFAULT 0.0
);

-- 2. Project Records
CREATE TABLE IF NOT EXISTS projects (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    project_name TEXT NOT NULL,
    client_id INTEGER NOT NULL,
    description TEXT,
    start_date TEXT,
    due_date TEXT,
    estimated_hours REAL DEFAULT 0.0,
    progress_percentage REAL DEFAULT 0.0,
    status TEXT DEFAULT 'Planning',
    FOREIGN KEY (client_id) REFERENCES clients(id) ON DELETE RESTRICT
);

-- 3. Time Logging Records: Upgraded with notes and billable status markers
CREATE TABLE IF NOT EXISTS time_entries (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    task TEXT NOT NULL,
    project_id INTEGER NOT NULL,
    hours REAL DEFAULT 0.0,
    date TEXT NOT NULL,
    notes TEXT,
    is_billable INTEGER DEFAULT 1, -- 1 = Billable, 0 = Non-Billable
    billed INTEGER DEFAULT 0,      -- 1 = Invoiced, 0 = Pending/Unbilled
    FOREIGN KEY (project_id) REFERENCES projects(id) ON DELETE CASCADE
);

-- 4. Billing Engine
CREATE TABLE IF NOT EXISTS invoices (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    invoice_number TEXT NOT NULL UNIQUE,
    client_id INTEGER NOT NULL,
    amount REAL DEFAULT 0.0,
    status TEXT DEFAULT 'Draft',
    date_created TEXT NOT NULL,
    date_due TEXT NOT NULL,
    date_paid TEXT,
    notes TEXT,
    FOREIGN KEY (client_id) REFERENCES clients(id) ON DELETE RESTRICT
);