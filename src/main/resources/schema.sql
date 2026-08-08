-- 1. Master Record: Clients
CREATE TABLE IF NOT EXISTS clients (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    email TEXT,
    company TEXT,
    hourly_rate REAL DEFAULT 0.0
);

-- 2. Project Records: Tied via strict client_id constraint
CREATE TABLE IF NOT EXISTS projects (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    project_name TEXT NOT NULL,
    client_id INTEGER NOT NULL,
    budget REAL DEFAULT 0.0,
    status TEXT DEFAULT 'Active',
    FOREIGN KEY (client_id) REFERENCES clients(id) ON DELETE RESTRICT
);

-- 3. Time Logging Records: Cascades deletion safely on parent project loss
CREATE TABLE IF NOT EXISTS time_entries (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    task TEXT NOT NULL,
    project_id INTEGER NOT NULL,
    hours REAL DEFAULT 0.0,
    date TEXT NOT NULL,
    billed INTEGER DEFAULT 0,
    FOREIGN KEY (project_id) REFERENCES projects(id) ON DELETE CASCADE
);

-- 4. Billing Engine: Captures cross-platform snapshot tracking
CREATE TABLE IF NOT EXISTS invoices (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    client_id INTEGER NOT NULL,
    amount REAL DEFAULT 0.0,
    status TEXT DEFAULT 'Draft',
    date_created TEXT NOT NULL,
    FOREIGN KEY (client_id) REFERENCES clients(id) ON DELETE RESTRICT
);