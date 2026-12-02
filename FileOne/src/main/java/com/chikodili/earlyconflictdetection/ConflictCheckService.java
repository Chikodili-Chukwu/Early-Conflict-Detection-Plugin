package com.chikodili.earlyconflictdetection;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.concurrency.AppExecutorUtil;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

@Service(Service.Level.PROJECT)
public final class ConflictCheckService implements Disposable {

    static final int CHECK_EVERY_SECONDS = 2;
    static final int FETCH_EVERY_SECONDS = 60;

    private final File repo;
    private final ConflictResults results;
    private Map<String, Set<Integer>> remoteChanges = Map.of();
    private long lastFetch = 0;
    private boolean compareAfterSave = false;
    private ScheduledFuture<?> timer;

    public ConflictCheckService(Project project) {
        this.repo = new File(project.getBasePath());
        this.results = new ConflictResults(project);
    }

    void start() {
        System.out.println("[check] started for " + repo);
        timer = AppExecutorUtil.getAppScheduledExecutorService()
                .scheduleWithFixedDelay(this::check, 0, CHECK_EVERY_SECONDS, TimeUnit.SECONDS);
    }

    private void check() {
        try {
            boolean fetched = false;
            long now = System.currentTimeMillis();
            if (now - lastFetch >= FETCH_EVERY_SECONDS * 1000L) {
                lastFetch = now;
                remoteChanges = RemoteChangeRetriever.getRemoteChanges(repo);
                fetched = true;
                System.out.println("[check] fetched, remote changes: " + remoteChanges);
            }

            Set<String> edited = LocalChangeTracker.takeEditedFiles(repo.getPath());
            if (!edited.isEmpty()) {
                saveFiles(edited);
                compareAfterSave = true;
                return;
            }
            if (!fetched && !compareAfterSave) {
                return;
            }
            compareAfterSave = false;

            Map<String, Set<Integer>> localChanges = LocalChangeTracker.getLocalChanges(repo);
            List<ConflictAnalyzer.Conflict> conflicts = ConflictAnalyzer.analyze(localChanges, remoteChanges);
            System.out.println("[check] local changes: " + localChanges + "  conflicts: " + conflicts);
            results.show(conflicts, repo);

        } catch (Throwable e) {
            System.out.println("Conflict check skipped: " + e);
            e.printStackTrace(System.out);
        }
    }

    private void saveFiles(Set<String> paths) {
        if (paths.isEmpty()) return;
        ApplicationManager.getApplication().invokeLater(() -> {
            FileDocumentManager documents = FileDocumentManager.getInstance();
            for (String path : paths) {
                VirtualFile file = LocalFileSystem.getInstance().findFileByPath(path);
                if (file == null) continue;
                Document document = documents.getCachedDocument(file);
                if (document != null && documents.isDocumentUnsaved(document)) {
                    documents.saveDocument(document);
                }
            }
        });
    }

    @Override
    public void dispose() {
        if (timer != null) timer.cancel(false);
    }
}
