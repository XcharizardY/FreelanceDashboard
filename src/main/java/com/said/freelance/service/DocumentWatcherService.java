package com.said.freelance.service;

import com.said.freelance.dao.ProjectDocumentDao;
import com.said.freelance.model.ProjectDocument;
import javafx.concurrent.ScheduledService;
import javafx.concurrent.Task;

import java.util.List;

/**
 * Polls project_documents for rows FileOrganizerStealth has written since
 * the last check. JavaFX has no built-in way to know when a separate Python
 * process commits to the shared SQLite file, so polling (rather than a
 * push/notify mechanism) is the simplest reliable option here.
 */
public class DocumentWatcherService extends ScheduledService<List<ProjectDocument>> {

    private final ProjectDocumentDao documentDao = new ProjectDocumentDao();

    public DocumentWatcherService() {
        // Runs on a daemon background thread by default (ScheduledService
        // uses a daemon Executor internally), so it won't block app exit.
    }

    @Override
    protected Task<List<ProjectDocument>> createTask() {
        return new Task<>() {
            @Override
            protected List<ProjectDocument> call() {
                return documentDao.getNewDocuments();
            }
        };
    }
}
