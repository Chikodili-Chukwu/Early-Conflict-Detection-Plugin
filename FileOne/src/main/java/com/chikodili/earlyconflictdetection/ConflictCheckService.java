package com.chikodili.earlyconflictdetection;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.concurrency.AppExecutorUtil;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

@Service(Service.Level.PROJECT)
public final class ConflictCheckService implements Disposable {

    static final int CHECK_EVERY_SECONDS = 2;
    static final int FETCH_EVERY_SECONDS = 10;
    static final long DIGEST_EVERY_MILLIS = 3 * 60 * 60 * 1000L;

    private final Project project;
    private final ConflictResults results;
    private File repo;
    private String branch;
    private Map<String, Set<Integer>> remoteChanges = Map.of();
    private long lastFetch = 0;
    private boolean compareAfterSave = false;
    private String lastProblem = null;
    private String lastConflicts = null;
    private ScheduledFuture<?> timer;

    public ConflictCheckService(Project project) {
        this.project = project;
        this.results = new ConflictResults(project);
    }

    void start() {
        String basePath = project.getBasePath();
        if (basePath == null) {
            return;
        }
        try {
            repo = new File(RemoteChangeRetriever.runGit(new File(basePath), "rev-parse", "--show-toplevel").trim());
        } catch (Exception notGit) {
            System.out.println("[check] " + basePath + " is not a git repository, nothing to watch");
            return;
        }
        System.out.println("[check] started for " + repo);
        timer = AppExecutorUtil.getAppScheduledExecutorService()
                .scheduleWithFixedDelay(this::check, 0, CHECK_EVERY_SECONDS, TimeUnit.SECONDS);
    }

    private void check() {
        boolean fetched = false;
        long now = System.currentTimeMillis();
        if (now - lastFetch >= FETCH_EVERY_SECONDS * 1000L) {
            lastFetch = now;
            try {
                fetchRemote();
                fetched = true;
                lastProblem = null;
            } catch (Throwable e) {
                report(e);
            }
        }
        if (branch == null) {
            return;
        }

        try {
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

            Map<String, Set<Integer>> localChanges = LocalChangeTracker.getLocalChanges(repo, branch);
            List<ConflictAnalyzer.Conflict> conflicts = ConflictAnalyzer.analyze(localChanges, remoteChanges);
            String description = "local changes: " + localChanges + "  conflicts: " + conflicts;
            if (!description.equals(lastConflicts)) {
                System.out.println("[check] " + description);
                lastConflicts = description;
            }
            results.show(conflicts, repo, branch);

        } catch (Throwable e) {
            report(e);
        }
    }

    private void fetchRemote() throws Exception {
        RemoteChangeRetriever.fetch(repo);
        branch = RemoteChangeRetriever.remoteBranch(repo);
        Map<String, Set<Integer>> latest = RemoteChangeRetriever.getRemoteChanges(repo, branch);
        if (!latest.equals(remoteChanges)) {
            System.out.println("[check] remote changes on " + branch + ": " + latest);
        }
        remoteChanges = latest;
        summarizeNewPushes();
        sendDigestIfDue();
    }

    private void summarizeNewPushes() throws Exception {
        Path lastSeenFile = Path.of(PathManager.getSystemPath(), "early-conflict-detection",
                Integer.toHexString(repo.getAbsolutePath().hashCode()) + ".txt");
        String newest = RemoteChangeRetriever.latestCommit(repo, branch);
        String lastSeen = Files.exists(lastSeenFile) ? Files.readString(lastSeenFile).trim() : null;
        if (newest.equals(lastSeen)) {
            return;
        }
        RemoteChangeRetriever.PushSummary summary;
        try {
            summary = RemoteChangeRetriever.newPushes(repo, lastSeen, branch);
        } catch (Exception unknownCommit) {
            summary = RemoteChangeRetriever.newPushes(repo, null, branch);
        }
        Files.createDirectories(lastSeenFile.getParent());
        Files.writeString(lastSeenFile, newest);
        results.showSummary(summary, summary.commits()
                + (summary.commits() == 1 ? " new commit on " : " new commits on ") + branch);
    }

    private void sendDigestIfDue() throws Exception {
        Path digestFile = Path.of(PathManager.getSystemPath(), "early-conflict-detection",
                Integer.toHexString(repo.getAbsolutePath().hashCode()) + "-digest.txt");
        String newest = RemoteChangeRetriever.latestCommit(repo, branch);
        long now = System.currentTimeMillis();
        Files.createDirectories(digestFile.getParent());
        if (!Files.exists(digestFile)) {
            Files.writeString(digestFile, newest + "\n" + now);
            return;
        }
        String[] saved = Files.readString(digestFile).trim().split("\\R");
        String since = saved[0];
        long lastDigest = saved.length > 1 ? Long.parseLong(saved[1]) : 0;
        if (now - lastDigest < DIGEST_EVERY_MILLIS) {
            return;
        }
        RemoteChangeRetriever.PushSummary summary;
        try {
            summary = RemoteChangeRetriever.newPushes(repo, since, branch);
        } catch (Exception unknownCommit) {
            summary = RemoteChangeRetriever.newPushes(repo, null, branch);
        }
        Files.writeString(digestFile, newest + "\n" + now);
        results.showSummary(summary, "Summary: " + summary.commits()
                + (summary.commits() == 1 ? " commit" : " commits") + " on " + branch + " in the last 3 hours");
    }

    private void report(Throwable e) {
        String problem = String.valueOf(e.getMessage()).trim();
        if (!problem.equals(lastProblem)) {
            System.out.println("Conflict check skipped: " + problem);
            lastProblem = problem;
        }
    }

    private void saveFiles(Set<String> paths) {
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
