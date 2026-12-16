#!/usr/bin/env python3
"""Write local window-focus *suggestions* to Freelance OS's SQLite inbox.

This script never writes to time_entries. It only creates PENDING rows in
time_suggestions, which must be reviewed and approved in the JavaFX app.

Install the one external dependency with:
    py -m pip install -r tools/requirements-time-inbox.txt

Copy config/time-tracker-rules.json.example to
config/time-tracker-rules.json, adjust the window-title rules, then run:
    py tools/time_inbox_tracker.py
"""

from __future__ import annotations

import json
import os
import sqlite3
import sys
import time
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path
from typing import Any

try:
    import pygetwindow as gw
except ImportError:  # pragma: no cover - an actionable startup failure
    print("PyGetWindow is required. Run: py -m pip install -r tools/requirements-time-inbox.txt", file=sys.stderr)
    raise SystemExit(1)


ROOT_DIR = Path(__file__).resolve().parents[1]
DEFAULT_CONFIG_PATH = ROOT_DIR / "config" / "time-tracker-rules.json"
LEGACY_DATABASE = (ROOT_DIR / "data" / "freelance.db").resolve()
# A window title is only used to recognize which project the user was in.
# Storing the whole title can capture document names, client names, URLs, etc.
MAX_SOURCE_WINDOW_CHARS = 200
SCHEMA_SQL = """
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
)
"""


@dataclass(frozen=True)
class Rule:
    title_contains: str
    project_name: str
    description: str


@dataclass
class Segment:
    rule: Rule
    title: str
    started_at: datetime


def default_database_path() -> Path:
    """Match DatabaseConnection.defaultDatabaseFile() in the Java app."""
    local_app_data = os.environ.get("LOCALAPPDATA")
    if local_app_data:
        return Path(local_app_data) / "FreelanceDashboard" / "freelance.db"
    return Path.home() / ".freelance-dashboard" / "freelance.db"


def resolve_database(config_path: Path, configured: Any) -> Path:
    if not configured:
        return default_database_path()

    path = Path(str(configured)).expanduser()
    if not path.is_absolute():
        path = config_path.parent / path
    resolved = path.resolve()

    # The old example pointed at the repo's data folder. Treat that value as
    # the per-user default; if the Java app has not migrated the file yet,
    # fall back to the legacy location instead of creating an empty database.
    if resolved == LEGACY_DATABASE:
        target = default_database_path()
        if not target.exists() and resolved.exists():
            return resolved
        return target
    return resolved


def truncate_window_title(title: str) -> str:
    if len(title) <= MAX_SOURCE_WINDOW_CHARS:
        return title
    return title[:MAX_SOURCE_WINDOW_CHARS] + "…"


def load_config(config_path: Path) -> tuple[Path, float, float, list[Rule]]:
    if not config_path.exists():
        example = config_path.with_suffix(config_path.suffix + ".example")
        print(f"Configuration not found: {config_path}\nCopy and edit: {example}", file=sys.stderr)
        raise SystemExit(2)

    try:
        raw: dict[str, Any] = json.loads(config_path.read_text(encoding="utf-8"))
        database = resolve_database(config_path, raw.get("database", ""))
        poll_seconds = max(float(raw.get("poll_interval_seconds", 5)), 1.0)
        minimum_minutes = max(float(raw.get("minimum_duration_minutes", 2)), 0.0)
        rules = [
            Rule(
                title_contains=str(rule["title_contains"]),
                project_name=str(rule["project_name"]),
                description=str(rule.get("description") or f"Window activity: {rule['title_contains']}"),
            )
            for rule in raw.get("rules", [])
            if rule.get("title_contains") and rule.get("project_name")
        ]
    except (OSError, ValueError, KeyError, TypeError, AttributeError) as exc:
        print(f"Invalid tracker configuration: {exc}", file=sys.stderr)
        raise SystemExit(2)

    if not rules:
        print("Add at least one title_contains/project_name rule before running the tracker.", file=sys.stderr)
        raise SystemExit(2)
    return database, poll_seconds, minimum_minutes, rules


def active_window_title() -> str:
    try:
        window = gw.getActiveWindow()
        return (window.title if window else "").strip()
    except Exception as exc:  # A transient Windows focus read should not stop collection.
        print(f"Could not read the active window: {exc}", file=sys.stderr)
        return ""


def match_rule(title: str, rules: list[Rule]) -> Rule | None:
    normalized = title.casefold()
    return next((rule for rule in rules if rule.title_contains.casefold() in normalized), None)


def ensure_schema(connection: sqlite3.Connection) -> None:
    connection.execute("PRAGMA foreign_keys = ON")
    connection.execute("PRAGMA busy_timeout = 5000")
    connection.execute(SCHEMA_SQL)
    connection.execute("CREATE INDEX IF NOT EXISTS idx_time_suggestions_pending ON time_suggestions(status, ended_at DESC)")


def project_id_for(connection: sqlite3.Connection, project_name: str) -> int | None:
    row = connection.execute(
        "SELECT id FROM projects WHERE lower(name) = lower(?) ORDER BY id LIMIT 1", (project_name,)
    ).fetchone()
    return int(row[0]) if row else None


def write_suggestion(database: Path, segment: Segment, ended_at: datetime, minimum_minutes: float) -> None:
    elapsed_seconds = (ended_at - segment.started_at).total_seconds()
    if elapsed_seconds < minimum_minutes * 60:
        return

    try:
        with sqlite3.connect(database, timeout=5) as connection:
            ensure_schema(connection)
            project_id = project_id_for(connection, segment.rule.project_name)
            connection.execute(
                """
                INSERT INTO time_suggestions
                    (project_id, source_window, suggested_description, duration_hours, started_at, ended_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                (
                    project_id,
                    truncate_window_title(segment.title),
                    segment.rule.description,
                    round(elapsed_seconds / 3600, 4),
                    segment.started_at.strftime("%Y-%m-%d %H:%M:%S"),
                    ended_at.strftime("%Y-%m-%d %H:%M:%S"),
                ),
            )
        target = segment.rule.project_name if project_id is not None else f"Unassigned (no project named '{segment.rule.project_name}')"
        print(f"Suggested {elapsed_seconds / 3600:.2f}h for {target}")
    except sqlite3.Error as exc:
        print(f"Could not write a time suggestion: {exc}", file=sys.stderr)


def run(config_path: Path) -> None:
    database, poll_seconds, minimum_minutes, rules = load_config(config_path)
    print(f"Time Inbox tracker running. Suggestions database: {database}")
    print("Press Ctrl+C to stop; the active matching segment will be saved if it meets the minimum duration.")

    current: Segment | None = None
    try:
        while True:
            now = datetime.now()
            title = active_window_title()
            rule = match_rule(title, rules)

            if current is not None and (rule is None or rule != current.rule):
                write_suggestion(database, current, now, minimum_minutes)
                current = None

            if rule is not None and current is None:
                current = Segment(rule=rule, title=title, started_at=now)

            time.sleep(poll_seconds)
    except KeyboardInterrupt:
        if current is not None:
            write_suggestion(database, current, datetime.now(), minimum_minutes)
        print("\nTime Inbox tracker stopped.")


if __name__ == "__main__":
    chosen_path = Path(sys.argv[1]).expanduser().resolve() if len(sys.argv) > 1 else DEFAULT_CONFIG_PATH
    run(chosen_path)
