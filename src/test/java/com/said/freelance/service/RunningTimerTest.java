package com.said.freelance.service;

import com.said.freelance.model.Project;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunningTimerTest {

    @AfterEach
    void stopAnyTimer() {
        RunningTimer.getInstance().stop();
    }

    @Test
    void stoppingAShortSessionRecordsAtLeastOneSecondWithoutDoubleSaving() {
        RunningTimer timer = RunningTimer.getInstance();
        Project project = new Project(7, "Website", 1, "Active", "", 10.0);

        timer.start(project, "   ");
        assertTrue(timer.isRunning());

        RunningTimer.Session session = timer.stop();
        assertNotNull(session);
        assertEquals(7, session.projectId());
        assertEquals("General Work", session.task());
        assertEquals(1.0 / 3600.0, session.hours(), 0.0000001);
        assertFalse(timer.isRunning());

        assertNull(timer.stop(), "A second stop must not produce a duplicate time entry");
    }
}
