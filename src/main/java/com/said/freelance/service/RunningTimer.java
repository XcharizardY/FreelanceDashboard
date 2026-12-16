package com.said.freelance.service;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Project;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Owns the running timer independently of the Time Tracker view. The old
 * implementation only saved when the Stop button was clicked or the view was
 * swapped out, so quitting from the tray silently discarded the session. This
 * class is also wired to a JVM shutdown hook, which covers tray exit, window
 * close, and normal process termination.
 */
public final class RunningTimer {

    private static final RunningTimer INSTANCE = new RunningTimer();
    private static final DateTimeFormatter TIMESTAMP =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static boolean shutdownHookInstalled = false;

    private int projectId = -1;
    private String task;
    private long startedAtNanos;
    private boolean running;

    private RunningTimer() {}

    public static RunningTimer getInstance() {
        return INSTANCE;
    }

    /** Installs the save-on-exit hook once per JVM. */
    public static synchronized void installShutdownHook() {
        if (shutdownHookInstalled) return;
        shutdownHookInstalled = true;
        Runtime.getRuntime().addShutdownHook(
            new Thread(RunningTimer.INSTANCE::saveIfRunning, "save-running-timer"));
    }

    public synchronized void start(Project project, String task) {
        this.projectId = project.getId();
        this.task = (task == null || task.isBlank()) ? "General Work" : task;
        // nanoTime is monotonic, so changing the system clock mid-session
        // cannot make the timer jump forwards or backwards.
        this.startedAtNanos = System.nanoTime();
        this.running = true;
    }

    public synchronized boolean isRunning() {
        return running;
    }

    public synchronized long elapsedSeconds() {
        if (!running) return 0;
        return Math.max(0, (System.nanoTime() - startedAtNanos) / 1_000_000_000L);
    }

    /**
     * Stops the clock and returns the session for the caller to persist.
     * Returns null when no timer was running, so shutdown can safely race a
     * normal Stop click without writing the entry twice.
     */
    public synchronized Session stop() {
        if (!running) return null;
        long seconds = Math.max(0, (System.nanoTime() - startedAtNanos) / 1_000_000_000L);
        // One second is the floor; a three-second accidental start must not
        // become the old 0.01 h (36 seconds) minimum-billing charge.
        double hours = Math.max(seconds / 3600.0, 1.0 / 3600.0);
        Session session = new Session(projectId, task, hours, LocalDateTime.now());
        running = false;
        return session;
    }

    private synchronized void saveIfRunning() {
        Session session = stop();
        if (session == null) return;
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(
                 "INSERT INTO time_entries (project_id, task_description, duration_hours, created_at) " +
                 "VALUES (?, ?, ?, ?)")) {
            stmt.setInt(1, session.projectId());
            stmt.setString(2, session.task());
            stmt.setDouble(3, session.hours());
            stmt.setString(4, session.endedAt().format(TIMESTAMP));
            stmt.executeUpdate();
        } catch (SQLException e) {
            System.err.println("RunningTimer: could not save the session on exit - " + e.getMessage());
        }
    }

    public record Session(int projectId, String task, double hours, LocalDateTime endedAt) {}
}
