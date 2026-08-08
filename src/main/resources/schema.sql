-- Clients Table
CREATE TABLE IF NOT EXISTS clients (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    email TEXT,
    company TEXT,
    hourly_rate REAL DEFAULT 0.0
);

-- Projects Table
CREATE TABLE IF NOT EXISTS projects (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    project_name TEXT NOT NULL,
    client_name TEXT NOT NULL,
    budget REAL DEFAULT 0.0,
    status TEXT DEFAULT 'Active'
);

-- Time Entries Table
CREATE TABLE IF NOT EXISTS time_entries (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    task TEXT NOT NULL,
    project TEXT NOT NULL,
    hours REAL DEFAULT 0.0,
    date TEXT NOT NULL,
    billed INTEGER DEFAULT 0
);

-- Invoices Table
CREATE TABLE IF NOT EXISTS invoices (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    client_name TEXT NOT NULL,
    amount REAL DEFAULT 0.0,
    status TEXT DEFAULT 'Pending'
);
